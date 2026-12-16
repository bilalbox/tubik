package com.github.libretube.player

import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.concurrent.ConcurrentHashMap

/**
 * Behaves like native `tubik-dsp` at 16 kHz mono PCM16: output comes in whole hops of negated
 * input, so a call can return zero frames while it buffers a partial hop; [reset] drops that hop.
 *
 * A scripted failure fills the output with [SENTINEL] and reports `failed` without consuming the
 * input, as the native bridge does for an error; a missing model fails every call. Scripted throws
 * model an engine that raises instead of reporting (a JNI or runtime error).
 */
internal class HopBufferingFakeEngine(
    private val failingProcessCalls: Set<Int> = emptySet(),
    private val failAll: Boolean = false,
    private val failDrain: Boolean = false,
    private val throwingProcessCalls: Set<Int> = emptySet(),
    private val throwAll: Boolean = false,
) : MusicRemovalProcessorEngine {
    override val sampleRate: Int = 16_000
    override val hopSize: Int = HOP
    override val latencySamples: Int = 0

    @Volatile override var isMutedForOverload: Boolean = false
    override val isUsingFallbackModel: Boolean = false

    private val pending = ArrayDeque<Short>()
    private var call = 0

    @Volatile var resets = 0

    /** Every thread that called [processBuffer]: more than one means the worker was restarted. */
    val processThreads: MutableSet<Thread> = ConcurrentHashMap.newKeySet()

    override fun configure(
        inputSampleRate: Int,
        inputChannels: Int,
        outputSampleRate: Int,
        outputChannels: Int,
        initialEnabled: Boolean,
    ) = Unit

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
    ): NativeProcessResult {
        processThreads += Thread.currentThread()
        val index = call++
        if (throwAll || index in throwingProcessCalls) {
            throw IllegalStateException("scripted engine error at call $index")
        }
        val out = outDirectBuf.duplicate().order(ByteOrder.nativeOrder())
        if (failAll || index in failingProcessCalls) {
            for (i in 0 until minOf(inFrames, outCapacityFrames)) {
                out.putShort(outOffsetBytes + i * 2, SENTINEL)
            }
            isMutedForOverload = enabled
            return NativeProcessResult(
                inFrames,
                isMuted = true,
                startsFromSilence = false,
                failed = true,
            )
        }
        isMutedForOverload = false
        val input = inDirectBuf.duplicate().order(ByteOrder.nativeOrder())
        for (i in 0 until inFrames) pending.addLast(input.getShort(inOffsetBytes + i * 2))
        val frames = minOf(pending.size / HOP * HOP, outCapacityFrames / HOP * HOP)
        for (i in 0 until frames) out.putShort(
            outOffsetBytes + i * 2,
            (-pending.removeFirst()).toShort(),
        )
        return NativeProcessResult(frames, isMuted = false, startsFromSilence = false)
    }

    @Suppress("LongParameterList") // Mirrors the native PCM drainBuffer ABI.
    override fun drainBuffer(
        isFloatPcm: Boolean,
        outDirectBuf: ByteBuffer,
        outOffsetBytes: Int,
        outCapacityFrames: Int,
        enabled: Boolean,
        playbackSpeed: Float,
    ): NativeProcessResult {
        if (throwAll) throw IllegalStateException("scripted drain error")
        val out = outDirectBuf.duplicate().order(ByteOrder.nativeOrder())
        if (failDrain || failAll) {
            for (i in 0 until outCapacityFrames.coerceAtMost(HOP)) {
                out.putShort(outOffsetBytes + i * 2, SENTINEL)
            }
            return NativeProcessResult(
                HOP,
                isMuted = true,
                startsFromSilence = false,
                failed = true,
            )
        }
        val frames = minOf(pending.size, outCapacityFrames)
        for (i in 0 until frames) out.putShort(
            outOffsetBytes + i * 2,
            (-pending.removeFirst()).toShort(),
        )
        return NativeProcessResult(frames, isMuted = false, startsFromSilence = false)
    }

    override fun processHop(hop: FloatArray, enabled: Boolean, playbackSpeed: Float) =
        NativeProcessResult(hop.size, isMuted = false, startsFromSilence = false)

    override fun reset() {
        resets++
        pending.clear()
        isMutedForOverload = false
    }

    override fun close() = Unit

    companion object {
        const val HOP = 512
        const val SENTINEL: Short = 0x7777
    }
}
