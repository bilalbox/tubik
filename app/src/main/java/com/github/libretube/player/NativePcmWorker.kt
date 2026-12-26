package com.github.libretube.player

import android.os.Process
import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.audio.AudioProcessor.AudioFormat
import androidx.media3.common.util.UnstableApi
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong
import java.util.concurrent.atomic.AtomicReference
import java.util.concurrent.locks.LockSupport
import java.util.concurrent.locks.ReentrantLock

internal class PcmSlot(capacityBytes: Int) {
    val buffer: ByteBuffer = ByteBuffer.allocateDirect(capacityBytes).order(ByteOrder.nativeOrder())
    var validBytes: Int = 0
    var frames: Int = 0
    var isFloatPcm: Boolean = false
    var enabled: Boolean = true
    var generation: Long = 0L
    var isEndOfStream: Boolean = false
}

internal class SpscPcmRingBuffer(
    val capacity: Int,
    slotCapacityBytes: Int,
) {
    private val slots = Array(capacity) { PcmSlot(slotCapacityBytes) }
    private val writeIdx = AtomicLong(0L)
    private val readIdx = AtomicLong(0L)

    val isEmpty: Boolean
        get() = writeIdx.get() <= readIdx.get()

    val size: Int
        get() = (writeIdx.get() - readIdx.get()).toInt().coerceAtLeast(0)

    fun offerBytes(
        src: ByteBuffer,
        bytesToCopy: Int,
        frameCount: Int,
        isFloat: Boolean,
        isEnabled: Boolean,
        gen: Long,
    ): Boolean {
        val w = writeIdx.get()
        if (w - readIdx.get() >= capacity) return false
        val slot = slots[(w % capacity).toInt()]
        slot.buffer.clear()
        val oldLimit = src.limit()
        src.limit(src.position() + bytesToCopy)
        slot.buffer.put(src)
        src.limit(oldLimit)
        slot.buffer.flip()
        slot.validBytes = bytesToCopy
        slot.frames = frameCount
        slot.isFloatPcm = isFloat
        slot.enabled = isEnabled
        slot.generation = gen
        slot.isEndOfStream = false
        writeIdx.set(w + 1L)
        return true
    }

    fun offerEos(isEnabled: Boolean, gen: Long): Boolean {
        val w = writeIdx.get()
        if (w - readIdx.get() >= capacity) return false
        val slot = slots[(w % capacity).toInt()]
        slot.validBytes = 0
        slot.frames = 0
        slot.enabled = isEnabled
        slot.generation = gen
        slot.isEndOfStream = true
        writeIdx.set(w + 1L)
        return true
    }

    fun peekWriteSlot(): PcmSlot? {
        val w = writeIdx.get()
        return if (w - readIdx.get() >= capacity) null else slots[(w % capacity).toInt()]
    }

    fun commitWriteSlot() = writeIdx.set(writeIdx.get() + 1L)

    fun peekReadSlot(): PcmSlot? {
        val r = readIdx.get()
        return if (r >= writeIdx.get()) null else slots[(r % capacity).toInt()]
    }

    fun commitReadSlot() = readIdx.set(readIdx.get() + 1L)

    fun discardOne(): Boolean {
        val r = readIdx.get()
        val removed = r < writeIdx.get()
        if (removed) readIdx.set(r + 1L)
        return removed
    }

    /**
     * Frames in committed, unread slots (diagnostics; exact only from the producer or consumer).
     */
    fun queuedFrames(): Long {
        var frames = 0L
        for (i in readIdx.get() until writeIdx.get()) frames += slots[(i % capacity).toInt()].frames
        return frames
    }
}

@OptIn(UnstableApi::class)
@Suppress("TooManyFunctions") // Encapsulates worker lifecycle, flush, ring progress, and counters.
internal class NativeWorkerCoordinator(
    private val engine: MusicRemovalProcessorEngine,
    private val inputRing: SpscPcmRingBuffer,
    private val outputRing: SpscPcmRingBuffer,
    private val flushGeneration: AtomicLong,
    private val playbackSpeedProvider: () -> Float,
    private val onOverloadChanged: (Boolean, Long, Long) -> Unit,
    private val formatProvider: () -> Pair<AudioFormat, AudioFormat>,
    /** Debug builds only: processing time against media duration, recorded per slot. */
    val realTimeFactor: RealTimeFactorHistogram? = null,
) {
    private val workerHandledFlushGen = AtomicLong(0L)
    private val nextWorkerId = AtomicLong(0L)
    private val activeWorkerId = AtomicLong(0L)
    private val workerRunning = AtomicBoolean(false)
    private val workerInFlight = AtomicBoolean(false)
    private val workerLifecycleLock = Any()
    private val workerExecutionLock = ReentrantLock()
    private val outputWaiterThread = AtomicReference<Thread?>(null)
    private val workerThreadRef = AtomicReference<Thread?>(null)

    /** Released input slots, and the producer waiting for one. */
    private val inputProgress = InputProgress(inputRing)

    private val output = GenerationOutput(outputRing, formatProvider, outputWaiterThread)

    @Volatile private var engineConfigured = false

    fun isGenerationActive(expectedGen: Long, workerId: Long): Boolean =
        workerRunning.get() &&
            activeWorkerId.get() == workerId &&
            flushGeneration.get() == expectedGen

    fun isInFlight(): Boolean = workerInFlight.get()

    fun isIdleForGeneration(expectedGen: Long): Boolean =
        inputRing.isEmpty && !workerInFlight.get() && workerHandledFlushGen.get() == expectedGen

    fun markNeedsConfigure() {
        engineConfigured = false
    }

    fun inputProgressCount(): Long = inputProgress.count.get()

    fun awaitInputSpace(timeoutNs: Long) = inputProgress.awaitSpace(timeoutNs)

    fun failureCount(): Long = output.failures.get()

    fun silenceFrames(): Long = output.silenceFrames.get()

    fun stopAndDrainInput() {
        val stopped = stop()
        while (outputRing.discardOne()) {
            // Ensure outputRing is empty after worker exit
        }
        if (stopped && workerExecutionLock.tryLock()) {
            try {
                while (inputRing.discardOne()) {
                    // Ensure inputRing is empty after worker exit
                }
            } finally {
                workerExecutionLock.unlock()
            }
        }
        engineConfigured = false
    }

    fun ensureStarted() {
        synchronized(workerLifecycleLock) {
            if (workerRunning.get()) return
            val workerId = nextWorkerId.incrementAndGet()
            activeWorkerId.set(workerId)
            workerRunning.set(true)
            val thread =
                Thread({ runLoop(workerId) }, "MusicRemoval-Worker").apply { isDaemon = true }
            workerThreadRef.set(thread)
            thread.start()
        }
    }

    fun stop(): Boolean {
        val thread: Thread?
        synchronized(workerLifecycleLock) {
            workerRunning.set(false)
            thread = workerThreadRef.getAndSet(null)
        }
        if (thread != null) {
            LockSupport.unpark(thread)
            if (Thread.currentThread() !== thread) {
                runCatching { thread.join(WORKER_JOIN_TIMEOUT_MS) }
            }
        }
        return thread == null || !thread.isAlive
    }

    fun unparkWorker() = LockSupport.unpark(workerThreadRef.get())

    fun awaitOutput(timeoutMs: Long) {
        val hasPendingWork = !inputRing.isEmpty || workerInFlight.get()
        if (!outputRing.isEmpty || timeoutMs <= 0L || !hasPendingWork) return
        val deadlineNs = System.nanoTime() + timeoutMs * NS_PER_MS_LONG
        outputWaiterThread.set(Thread.currentThread())
        try {
            while (outputRing.isEmpty && (!inputRing.isEmpty || workerInFlight.get())) {
                val remainingNs = deadlineNs - System.nanoTime()
                if (remainingNs <= 0L) break
                LockSupport.parkNanos(remainingNs.coerceAtMost(WAIT_SLICE_NS))
            }
        } finally {
            outputWaiterThread.compareAndSet(Thread.currentThread(), null)
        }
    }

    private fun runLoop(myWorkerId: Long) {
        runCatching { Process.setThreadPriority(Process.THREAD_PRIORITY_URGENT_AUDIO) }
        workerExecutionLock.lock()
        try {
            while (workerRunning.get() && activeWorkerId.get() == myWorkerId) {
                stepOnce(myWorkerId)
            }
        } finally {
            workerInFlight.set(false)
            synchronized(workerLifecycleLock) {
                if (activeWorkerId.get() == myWorkerId) {
                    engine.close()
                    workerThreadRef.compareAndSet(Thread.currentThread(), null)
                    workerRunning.set(false)
                }
            }
            workerExecutionLock.unlock()
            LockSupport.unpark(outputWaiterThread.get())
            inputProgress.wake()
        }
    }

    private fun stepOnce(myWorkerId: Long) {
        handlePendingFlush()
        workerInFlight.set(true)
        val inSlot = inputRing.peekReadSlot()
        if (inSlot == null) {
            workerInFlight.set(false)
            LockSupport.unpark(outputWaiterThread.get())
            if (shouldPark(myWorkerId)) {
                LockSupport.park()
            }
            return
        }

        val slotGen = inSlot.generation
        if (!isGenerationActive(slotGen, myWorkerId)) {
            inputProgress.commit()
            handlePendingFlush()
            return
        }

        if (!engineConfigured) {
            val (inFmt, outFmt) = formatProvider()
            val outRate = outFmt.sampleRate.takeIf { it > 0 } ?: inFmt.sampleRate
            val outCh = outFmt.channelCount.coerceAtLeast(1)
            engine.configure(inFmt.sampleRate, inFmt.channelCount, outRate, outCh, inSlot.enabled)
            output.start(inFmt.sampleRate, outRate)
            engineConfigured = true
        }
        if (inSlot.isEndOfStream) {
            val eosEnabled = inSlot.enabled
            inputProgress.commit()
            drainEngineToOutput(eosEnabled, slotGen, myWorkerId)
        } else {
            processInputSlot(inSlot, slotGen, myWorkerId)
        }
    }

    private fun shouldPark(myWorkerId: Long): Boolean =
        workerRunning.get() &&
            activeWorkerId.get() == myWorkerId &&
            inputRing.isEmpty &&
            workerHandledFlushGen.get() == flushGeneration.get()

    private fun processInputSlot(inSlot: PcmSlot, slotGen: Long, myWorkerId: Long) {
        val outSlot = awaitOutputWriteSlot(slotGen, myWorkerId)
        if (outSlot == null) {
            inputProgress.commit()
            return
        }
        // The producer may refill the slot as soon as it is released: read it before that.
        val frames = inSlot.frames
        val enabled = inSlot.enabled
        val startedNs = if (realTimeFactor != null) System.nanoTime() else 0L
        val res =
            engine.processBuffer(
                inDirectBuf = inSlot.buffer,
                inOffsetBytes = 0,
                inFrames = frames,
                isFloatPcm = inSlot.isFloatPcm,
                outDirectBuf = outSlot.buffer,
                outOffsetBytes = 0,
                outCapacityFrames = output.capacityFrames(),
                enabled = enabled,
                playbackSpeed = playbackSpeedProvider(),
            )
        realTimeFactor?.recordMedia(
            System.nanoTime() - startedNs,
            frames,
            formatProvider().first.sampleRate,
            playbackSpeedProvider(),
        )
        inputProgress.commit()
        if (!isGenerationActive(slotGen, myWorkerId)) {
            handlePendingFlush()
        } else if (res.failed) {
            // A known failure: its output is unusable and what it was given, plus anything the
            // engine buffered, is not represented. The reset keeps that buffered work from playing
            // later (and makes the gate fade speech back in); the owed duration is heard as
            // silence.
            output.addSource(frames)
            engine.reset()
            onOverloadChanged(enabled || engine.isMutedForOverload, slotGen, myWorkerId)
            output.writeOwedSilence(outSlot, slotGen) { awaitOutputWriteSlot(slotGen, myWorkerId) }
        } else {
            output.addSource(frames)
            onOverloadChanged(engine.isMutedForOverload, slotGen, myWorkerId)
            if (res.framesWritten > 0) output.commit(outSlot, res.framesWritten, slotGen)
        }
    }

    private fun drainEngineToOutput(enabled: Boolean, slotGen: Long, myWorkerId: Long) {
        val (_, outFmt) = formatProvider()
        val outFloat = outFmt.encoding == C.ENCODING_PCM_FLOAT

        var draining = true
        while (draining && isGenerationActive(slotGen, myWorkerId)) {
            val outSlot = awaitOutputWriteSlot(slotGen, myWorkerId)
            if (outSlot == null) {
                draining = false
            } else {
                val res =
                    engine.drainBuffer(
                        isFloatPcm = outFloat,
                        outDirectBuf = outSlot.buffer,
                        outOffsetBytes = 0,
                        outCapacityFrames = output.capacityFrames(),
                        enabled = enabled,
                        playbackSpeed = playbackSpeedProvider(),
                    )
                if (!isGenerationActive(slotGen, myWorkerId)) {
                    draining = false
                } else if (res.failed) {
                    engine.reset()
                    onOverloadChanged(enabled || engine.isMutedForOverload, slotGen, myWorkerId)
                    output.writeOwedSilence(outSlot, slotGen) {
                        awaitOutputWriteSlot(slotGen, myWorkerId)
                    }
                    draining = false
                } else {
                    onOverloadChanged(engine.isMutedForOverload, slotGen, myWorkerId)
                    if (res.framesWritten <= 0) {
                        draining = false
                    } else {
                        output.commit(outSlot, res.framesWritten, slotGen)
                    }
                }
            }
        }
    }

    private fun awaitOutputWriteSlot(gen: Long, workerId: Long): PcmSlot? {
        var found: PcmSlot? = null
        while (found == null && isGenerationActive(gen, workerId)) {
            found = outputRing.peekWriteSlot()
            if (found == null) LockSupport.parkNanos(OUTPUT_BACKPRESSURE_PARK_NS)
        }
        return found
    }

    private fun handlePendingFlush() {
        val currentGen = flushGeneration.get()
        if (workerHandledFlushGen.get() == currentGen) return
        var discarding = true
        while (discarding) {
            val head = inputRing.peekReadSlot()
            if (head != null && head.generation < currentGen) {
                inputProgress.discard()
            } else {
                discarding = false
            }
        }
        engine.reset()
        output.reset()
        workerHandledFlushGen.set(currentGen)
    }

    companion object {
        const val OUTPUT_SLOT_BYTES = 65_536
        private const val NS_PER_MS_LONG = 1_000_000L
        private const val WAIT_SLICE_NS = 5_000_000L
        private const val OUTPUT_BACKPRESSURE_PARK_NS = 1_000_000L
        private const val WORKER_JOIN_TIMEOUT_MS = 500L
    }
}
