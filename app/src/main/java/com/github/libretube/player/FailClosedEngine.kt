package com.github.libretube.player

import java.nio.ByteBuffer

/**
 * Turns anything [engine] throws into the known-failure result, so the worker answers it like a
 * native error (silence of the owed duration, Overload Mute, reset) instead of dying and being
 * restarted by the next `queueInput` on the same slot. Configure, reset and close failures are
 * absorbed: a later process call then fails closed. Nothing unprocessed can reach the output.
 */
internal class FailClosedEngine(private val engine: MusicRemovalProcessorEngine) :
    MusicRemovalProcessorEngine by engine {

    override fun configure(
        inputSampleRate: Int,
        inputChannels: Int,
        outputSampleRate: Int,
        outputChannels: Int,
        initialEnabled: Boolean,
    ) {
        val _ = runCatching {
            engine.configure(
                inputSampleRate,
                inputChannels,
                outputSampleRate,
                outputChannels,
                initialEnabled,
            )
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
        failClosed(enabled) {
            engine.processBuffer(
                inDirectBuf,
                inOffsetBytes,
                inFrames,
                isFloatPcm,
                outDirectBuf,
                outOffsetBytes,
                outCapacityFrames,
                enabled,
                playbackSpeed,
            )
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
        failClosed(enabled) {
            engine.drainBuffer(
                isFloatPcm,
                outDirectBuf,
                outOffsetBytes,
                outCapacityFrames,
                enabled,
                playbackSpeed,
            )
        }

    override fun processHop(hop: FloatArray, enabled: Boolean, playbackSpeed: Float) =
        failClosed(enabled) { engine.processHop(hop, enabled, playbackSpeed) }

    override fun reset() {
        val _ = runCatching { engine.reset() }
    }

    override fun close() {
        val _ = runCatching { engine.close() }
    }

    private inline fun failClosed(
        enabled: Boolean,
        call: () -> NativeProcessResult,
    ): NativeProcessResult =
        runCatching(call).getOrElse {
            NativeProcessResult(0, isMuted = enabled, startsFromSilence = false, failed = true)
        }
}
