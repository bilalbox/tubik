package com.github.libretube.player

import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.audio.AudioProcessor.AudioFormat
import androidx.media3.common.util.UnstableApi
import java.util.concurrent.atomic.AtomicLong
import java.util.concurrent.atomic.AtomicReference
import java.util.concurrent.locks.LockSupport

/**
 * The worker's side of the input ring: it releases slots, counts them as progress and wakes a
 * producer waiting for room. A stall is no progress while the producer waits.
 */
internal class InputProgress(private val inputRing: SpscPcmRingBuffer) {
    val count = AtomicLong(0L)
    private val waiter = AtomicReference<Thread?>(null)

    /** Releases the head slot after processing it. */
    fun commit() {
        inputRing.commitReadSlot()
        released()
    }

    /** Drops a stale head slot (an older generation). */
    fun discard() {
        inputRing.discardOne()
        released()
    }

    fun wake() = LockSupport.unpark(waiter.get())

    /** Parks the producer for at most [timeoutNs] until a slot is free. */
    fun awaitSpace(timeoutNs: Long) {
        if (inputRing.size < inputRing.capacity || timeoutNs <= 0L) return
        val current = Thread.currentThread()
        waiter.set(current)
        try {
            if (inputRing.size >= inputRing.capacity) LockSupport.parkNanos(timeoutNs)
        } finally {
            waiter.compareAndSet(current, null)
        }
    }

    private fun released() {
        count.incrementAndGet()
        wake()
    }
}

/**
 * The worker's side of the output ring for one stream generation. It commits engine output and
 * keeps a [FrameAccount] of media taken from the input ring against output written, so a known
 * engine failure can be answered with exactly the owed duration of silence.
 */
@OptIn(UnstableApi::class)
internal class GenerationOutput(
    private val outputRing: SpscPcmRingBuffer,
    private val formatProvider: () -> Pair<AudioFormat, AudioFormat>,
    private val outputWaiter: AtomicReference<Thread?>,
) {
    private var account: FrameAccount? = null

    /** Known engine failures answered with silence, and that silence, since construction. */
    val failures = AtomicLong(0L)
    val silenceFrames = AtomicLong(0L)

    fun start(inputRate: Int, outputRate: Int) {
        account = FrameAccount(inputRate.coerceAtLeast(1), outputRate.coerceAtLeast(1))
    }

    fun reset() {
        account?.reset()
    }

    fun addSource(frames: Int) {
        account?.addSource(frames.toLong())
    }

    /** Frames of the output format that fit one output slot. */
    fun capacityFrames(): Int = NativeWorkerCoordinator.OUTPUT_SLOT_BYTES / bytesPerFrame()

    fun commit(slot: PcmSlot, frames: Int, generation: Long) {
        slot.validBytes = frames * bytesPerFrame()
        slot.frames = frames
        slot.generation = generation
        account?.addOutput(frames.toLong())
        outputRing.commitWriteSlot()
        LockSupport.unpark(outputWaiter.get())
    }

    /**
     * Writes the duration this generation owes as silence, starting in [firstSlot] and taking
     * further slots from [nextSlot] (null once the generation is abandoned).
     */
    fun writeOwedSilence(firstSlot: PcmSlot, generation: Long, nextSlot: () -> PcmSlot?) {
        val bytesPerFrame = bytesPerFrame()
        var owed = account?.owedOutputFrames ?: 0L
        failures.incrementAndGet()
        silenceFrames.addAndGet(owed)
        var slot: PcmSlot? = firstSlot
        while (owed > 0L && slot != null) {
            val frames = owed.coerceAtMost(capacityFrames().toLong()).toInt()
            val buffer = slot.buffer
            buffer.clear()
            repeat(frames * bytesPerFrame) { buffer.put(0) }
            commit(slot, frames, generation)
            owed -= frames
            if (owed > 0L) slot = nextSlot()
        }
    }

    private fun bytesPerFrame(): Int {
        val (_, outFmt) = formatProvider()
        val sampleBytes = if (outFmt.encoding == C.ENCODING_PCM_FLOAT) FLOAT_BYTES else SHORT_BYTES
        return outFmt.channelCount.coerceAtLeast(1) * sampleBytes
    }

    private companion object {
        const val FLOAT_BYTES = 4
        const val SHORT_BYTES = 2
    }
}
