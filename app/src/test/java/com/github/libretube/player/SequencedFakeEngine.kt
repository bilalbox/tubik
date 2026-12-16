package com.github.libretube.player

import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Semaphore
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger

/**
 * A 16 kHz mono PCM16 engine that negates every sample, so passthrough leaks and reordering are
 * both visible. While [hold] is set, each process call waits on [release] (bounded by
 * [holdTimeoutMs]) after counting down [entered].
 */
internal class SequencedFakeEngine(private val holdTimeoutMs: Long = 5_000L) :
    MusicRemovalProcessorEngine {
    override val sampleRate: Int = 16_000
    override val hopSize: Int = 512
    override val latencySamples: Int = 0

    @Volatile override var isMutedForOverload: Boolean = false
    override val isUsingFallbackModel: Boolean = false

    @Volatile var hold: Boolean = false

    /** Set to make the held call report Overload Mute, so stale notifications are detectable. */
    @Volatile var muteWhileHeld: Boolean = false

    @Volatile var release = CountDownLatch(1)
    @Volatile var entered = CountDownLatch(1)

    /** When set, each process call takes one permit (bounded wait), so tests pace the worker. */
    @Volatile var permits: Semaphore? = null

    val processCalls = AtomicInteger(0)
    val resetCalls = AtomicInteger(0)
    val closeCalls = AtomicInteger(0)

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
        processCalls.incrementAndGet()
        permits?.tryAcquire(holdTimeoutMs, TimeUnit.MILLISECONDS)
        var heldMuted = false
        if (hold) {
            entered.countDown()
            release.await(holdTimeoutMs, TimeUnit.MILLISECONDS)
            heldMuted = muteWhileHeld
        }
        val output = outDirectBuf.duplicate().order(ByteOrder.nativeOrder())
        val frames = minOf(inFrames, outCapacityFrames)
        return when {
            heldMuted -> {
                // A stale muted result: silence and Overload Mute, as a slow native hop reports.
                isMutedForOverload = true
                for (i in 0 until frames) output.putShort(outOffsetBytes + i * SHORT_BYTES, 0)
                NativeProcessResult(frames, isMuted = true, startsFromSilence = false)
            }
            else -> {
                isMutedForOverload = false
                val input = inDirectBuf.duplicate().order(ByteOrder.nativeOrder())
                for (i in 0 until frames) {
                    val sample = input.getShort(inOffsetBytes + i * SHORT_BYTES)
                    output.putShort(outOffsetBytes + i * SHORT_BYTES, (-sample).toShort())
                }
                NativeProcessResult(frames, isMuted = false, startsFromSilence = false)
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
    ): NativeProcessResult = NativeProcessResult(0, isMuted = false, startsFromSilence = false)

    override fun processHop(
        hop: FloatArray,
        enabled: Boolean,
        playbackSpeed: Float,
    ): NativeProcessResult =
        NativeProcessResult(hop.size, isMuted = false, startsFromSilence = false)

    override fun reset() {
        resetCalls.incrementAndGet()
        isMutedForOverload = false
    }

    override fun close() {
        closeCalls.incrementAndGet()
    }

    private companion object {
        const val SHORT_BYTES = 2
    }
}
