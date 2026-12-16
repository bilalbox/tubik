package com.github.libretube.player

import com.github.libretube.domain.PlaybackPolicy
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.Locale

data class ModelBlobs(
    val primary: ByteArray?,
    val fallback: ByteArray?,
    val vad: ByteArray?,
)

/**
 * One process or drain call.
 *
 * [failed] marks a known failure (no native handle, or a native error): the call produced no usable
 * output, so [framesWritten] and the output buffer must be ignored, and the media it was given is
 * not represented. Zero frames without [failed] is valid buffering (warm-up, a partial hop) and
 * must never be treated as a failure.
 */
data class NativeProcessResult(
    val framesWritten: Int,
    val isMuted: Boolean,
    val startsFromSilence: Boolean,
    val failed: Boolean = false,
)

data class NativeMusicRemovalConfig(
    val intraOpThreads: Int = 1,
    val enableXnnpack: Boolean = true,
    val enablePostFilter: Boolean = true,
    val requireVadGate: Boolean = true,
    val overloadSustainHops: Int = 0,
    val downshiftSustainHops: Int = 0,
    /** Platform log (Android: Log.w). Default is a no-op. */
    val logWarn: (tag: String, message: String) -> Unit = { _, _ -> },
    /** Human-readable device label for overload telemetry. */
    val deviceLabel: () -> String = { "Unknown Device" },
    val onOverloadMuted: (device: String, measuredRate: Double) -> Unit = { device, rate ->
        logWarn(
            NativeMusicRemovalEngine.TAG,
            "Music Removal overload on $device: measured rate ${"%.2f".format(Locale.US, rate)}x, muting audio",
        )
    },
)

interface MusicRemovalProcessorEngine : AutoCloseable {
    val sampleRate: Int
    val hopSize: Int
    val latencySamples: Int
    val isMutedForOverload: Boolean
    val isUsingFallbackModel: Boolean

    /** False when the speech model could not start, so the engine can only mute. */
    val isAvailable: Boolean
        get() = true

    fun configure(
        inputSampleRate: Int,
        inputChannels: Int,
        outputSampleRate: Int,
        outputChannels: Int,
        initialEnabled: Boolean,
    )

    @Suppress("LongParameterList") // Mirrors the native PCM processBuffer ABI.
    fun processBuffer(
        inDirectBuf: ByteBuffer,
        inOffsetBytes: Int,
        inFrames: Int,
        isFloatPcm: Boolean,
        outDirectBuf: ByteBuffer,
        outOffsetBytes: Int,
        outCapacityFrames: Int,
        enabled: Boolean,
        playbackSpeed: Float,
    ): NativeProcessResult

    @Suppress("LongParameterList") // Mirrors the native PCM drainBuffer ABI.
    fun drainBuffer(
        isFloatPcm: Boolean,
        outDirectBuf: ByteBuffer,
        outOffsetBytes: Int,
        outCapacityFrames: Int,
        enabled: Boolean,
        playbackSpeed: Float,
    ): NativeProcessResult

    fun processHop(
        hop: FloatArray,
        enabled: Boolean,
        playbackSpeed: Float = 1.0f,
    ): NativeProcessResult

    fun reset()
}

class NativeMusicRemovalEngine(
    private val modelBlobsProvider: () -> ModelBlobs,
    private val config: NativeMusicRemovalConfig = NativeMusicRemovalConfig(),
) : MusicRemovalProcessorEngine {

    private val handleLock = Any()

    @Volatile private var nativeHandle: Long = 0L
    private var cachedBlobs: ModelBlobs? = null
    private var configuredInRate = 0
    private var configuredInChannels = 0
    private var configuredOutRate = 0
    private var configuredOutChannels = 0
    private var lastEnabled: Boolean? = null
    private var lastSpeed = Float.NaN

    private val statusBuf = IntArray(STATUS_FIELD_COUNT)
    private var hopInBuf: ByteBuffer? = null
    private var hopOutBuf: ByteBuffer? = null

    @Volatile
    override var sampleRate: Int = DEFAULT_SAMPLE_RATE
        private set

    @Volatile
    override var hopSize: Int = DEFAULT_HOP_SIZE
        private set

    @Volatile
    override var latencySamples: Int = 0
        private set

    @Volatile
    override var isMutedForOverload: Boolean = false
        private set

    @Volatile
    override var isUsingFallbackModel: Boolean = false
        private set

    override val isAvailable: Boolean
        get() = nativeHandle != 0L

    override fun configure(
        inputSampleRate: Int,
        inputChannels: Int,
        outputSampleRate: Int,
        outputChannels: Int,
        initialEnabled: Boolean,
    ) =
        synchronized(handleLock) {
            val valid =
                inputSampleRate > 0 &&
                    inputChannels > 0 &&
                    outputSampleRate > 0 &&
                    outputChannels > 0
            if (valid) {
                val sameGeometry =
                    nativeHandle != 0L &&
                        configuredInRate == inputSampleRate &&
                        configuredInChannels == inputChannels &&
                        configuredOutRate == outputSampleRate &&
                        configuredOutChannels == outputChannels
                if (sameGeometry) {
                    NativeMusicRemovalBridge.nativeReset(nativeHandle)
                    NativeMusicRemovalBridge.nativeSetEnabled(nativeHandle, initialEnabled)
                    lastEnabled = initialEnabled
                    isMutedForOverload = false
                } else {
                    createNativeHandle(
                        inputSampleRate,
                        inputChannels,
                        outputSampleRate,
                        outputChannels,
                        initialEnabled,
                    )
                }
            }
        }

    private fun createNativeHandle(
        inputSampleRate: Int,
        inputChannels: Int,
        outputSampleRate: Int,
        outputChannels: Int,
        initialEnabled: Boolean,
    ) {
        destroyHandle()
        if (!NativeMusicRemovalBridge.ensureLoaded()) return

        val blobs =
            cachedBlobs
                ?: runCatching { modelBlobsProvider() }.getOrNull()?.also { cachedBlobs = it }
        val handle =
            NativeMusicRemovalBridge.nativeCreate(
                primaryModel = blobs?.primary,
                fallbackModel = blobs?.fallback,
                vadModel = blobs?.vad,
                inputSampleRate = inputSampleRate,
                inputChannels = inputChannels,
                outputSampleRate = outputSampleRate,
                outputChannels = outputChannels,
                intraOpThreads = config.intraOpThreads,
                enableXnnpack = config.enableXnnpack,
                enablePostFilter = config.enablePostFilter,
                requireVadGate = config.requireVadGate,
                overloadSustainHops = config.overloadSustainHops,
                downshiftSustainHops = config.downshiftSustainHops,
                initialEnabled = initialEnabled,
                initialPlaybackSpeed = 1.0f,
            )
        if (handle != 0L) {
            nativeHandle = handle
            configuredInRate = inputSampleRate
            configuredInChannels = inputChannels
            configuredOutRate = outputSampleRate
            configuredOutChannels = outputChannels
            lastEnabled = initialEnabled
            lastSpeed = 1.0f
            NativeMusicRemovalBridge.nativeGetStatus(handle, statusBuf)
            applyStatus(statusBuf)
        }
    }

    @Suppress("LongParameterList") // Mirrors the native PCM processBuffer ABI.
    override fun processBuffer(
        inDirectBuf: ByteBuffer,
        inOffsetBytes: Int,
        inFrames: Int,
        isFloatPcm: Boolean,
        outDirectBuf: ByteBuffer,
        outOffsetBytes: Int,
        outCapacityFrames: Int,
        enabled: Boolean,
        playbackSpeed: Float,
    ): NativeProcessResult =
        synchronized(handleLock) {
            val handle = nativeHandle
            if (handle == 0L) {
                isMutedForOverload = enabled
                NativeProcessResult(0, isMuted = enabled, startsFromSilence = false, failed = true)
            } else {
                syncRuntimeControls(handle, enabled, playbackSpeed)
                val written =
                    NativeMusicRemovalBridge.nativeProcessBuffer(
                        handle = handle,
                        inDirectBuf = inDirectBuf,
                        inOffsetBytes = inOffsetBytes,
                        inFrames = inFrames,
                        isFloatPcm = isFloatPcm,
                        outDirectBuf = outDirectBuf,
                        outOffsetBytes = outOffsetBytes,
                        outCapacityFrames = outCapacityFrames,
                        outStatus = statusBuf,
                    )
                if (written < 0) {
                    NativeProcessResult(0, isMuted = true, startsFromSilence = false, failed = true)
                } else {
                    buildResult(written)
                }
            }
        }

    @Suppress("LongParameterList") // Mirrors the native PCM drainBuffer ABI.
    override fun drainBuffer(
        isFloatPcm: Boolean,
        outDirectBuf: ByteBuffer,
        outOffsetBytes: Int,
        outCapacityFrames: Int,
        enabled: Boolean,
        playbackSpeed: Float,
    ): NativeProcessResult =
        synchronized(handleLock) {
            val handle = nativeHandle
            if (handle == 0L) {
                NativeProcessResult(0, isMuted = enabled, startsFromSilence = false, failed = true)
            } else {
                syncRuntimeControls(handle, enabled, playbackSpeed)
                val written =
                    NativeMusicRemovalBridge.nativeDrainBuffer(
                        handle = handle,
                        isFloatPcm = isFloatPcm,
                        outDirectBuf = outDirectBuf,
                        outOffsetBytes = outOffsetBytes,
                        outCapacityFrames = outCapacityFrames,
                        outStatus = statusBuf,
                    )
                if (written < 0) {
                    NativeProcessResult(0, isMuted = true, startsFromSilence = false, failed = true)
                } else {
                    buildResult(written)
                }
            }
        }

    override fun processHop(
        hop: FloatArray,
        enabled: Boolean,
        playbackSpeed: Float,
    ): NativeProcessResult =
        synchronized(handleLock) {
            if (nativeHandle == 0L) {
                configure(DEFAULT_SAMPLE_RATE, 1, DEFAULT_SAMPLE_RATE, 1, enabled)
            }
            val inBuf =
                hopInBuf?.takeIf { it.capacity() >= hop.size * FLOAT_BYTES }
                    ?: ByteBuffer.allocateDirect(hop.size * FLOAT_BYTES)
                        .order(ByteOrder.nativeOrder())
                        .also { hopInBuf = it }
            val outBuf =
                hopOutBuf?.takeIf { it.capacity() >= hop.size * FLOAT_BYTES }
                    ?: ByteBuffer.allocateDirect(hop.size * FLOAT_BYTES)
                        .order(ByteOrder.nativeOrder())
                        .also { hopOutBuf = it }
            inBuf.clear()
            inBuf.asFloatBuffer().put(hop)
            outBuf.clear()
            processBuffer(
                inDirectBuf = inBuf,
                inOffsetBytes = 0,
                inFrames = hop.size,
                isFloatPcm = true,
                outDirectBuf = outBuf,
                outOffsetBytes = 0,
                outCapacityFrames = hop.size,
                enabled = enabled,
                playbackSpeed = playbackSpeed,
            )
        }

    override fun reset() =
        synchronized(handleLock) {
            val handle = nativeHandle
            if (handle != 0L) {
                NativeMusicRemovalBridge.nativeReset(handle)
                isMutedForOverload = false
            }
        }

    override fun close() =
        synchronized(handleLock) {
            destroyHandle()
            cachedBlobs = null
        }

    private fun syncRuntimeControls(handle: Long, enabled: Boolean, playbackSpeed: Float) {
        if (lastEnabled != enabled) {
            lastEnabled = enabled
            NativeMusicRemovalBridge.nativeSetEnabled(handle, enabled)
        }
        if (lastSpeed != playbackSpeed) {
            lastSpeed = playbackSpeed
            NativeMusicRemovalBridge.nativeSetPlaybackSpeed(handle, playbackSpeed)
        }
    }

    private fun buildResult(written: Int): NativeProcessResult {
        applyStatus(statusBuf)
        return NativeProcessResult(
            framesWritten = written,
            isMuted = statusBuf[IDX_MUTED] != 0,
            startsFromSilence = statusBuf[IDX_STARTS_FROM_SILENCE] != 0,
        )
    }

    private fun applyStatus(status: IntArray) {
        if (status[IDX_SAMPLE_RATE] > 0) sampleRate = status[IDX_SAMPLE_RATE]
        if (status[IDX_HOP_SIZE] > 0) hopSize = status[IDX_HOP_SIZE]
        latencySamples = status[IDX_LATENCY]
        val wasMuted = isMutedForOverload
        val nowMuted = status[IDX_MUTED] != 0
        isMutedForOverload = nowMuted
        isUsingFallbackModel = status[IDX_USING_FALLBACK] != 0
        if (!wasMuted && nowMuted) {
            config.onOverloadMuted(config.deviceLabel(), 0.0)
        }
    }

    private fun destroyHandle() =
        synchronized(handleLock) {
            val handle = nativeHandle
            nativeHandle = 0L
            configuredInRate = 0
            configuredInChannels = 0
            configuredOutRate = 0
            configuredOutChannels = 0
            lastEnabled = null
            lastSpeed = Float.NaN
            isMutedForOverload = false
            isUsingFallbackModel = false
            latencySamples = 0
            if (handle != 0L) {
                NativeMusicRemovalBridge.nativeDestroy(handle)
            }
        }

    companion object {
        internal const val TAG = "NativeMusicRemoval"
        const val DEFAULT_SAMPLE_RATE = 16_000
        const val DEFAULT_HOP_SIZE = 512
        const val MAX_SPEED_WITH_MUSIC_REMOVAL = PlaybackPolicy.MAX_SPEED_WITH_MUSIC_REMOVAL

        private const val FLOAT_BYTES = 4
        private const val STATUS_FIELD_COUNT = 6
        private const val IDX_SAMPLE_RATE = 0
        private const val IDX_HOP_SIZE = 1
        private const val IDX_LATENCY = 2
        private const val IDX_MUTED = 3
        private const val IDX_USING_FALLBACK = 4
        private const val IDX_STARTS_FROM_SILENCE = 5

        fun clampPlaybackSpeed(speed: Float, musicRemovalEnabled: Boolean): Float =
            if (NativeMusicRemovalBridge.ensureLoaded()) {
                NativeMusicRemovalBridge.nativeClampPlaybackSpeed(speed, musicRemovalEnabled)
            } else {
                PlaybackPolicy.clampPlaybackSpeed(speed, musicRemovalEnabled)
            }
    }
}
