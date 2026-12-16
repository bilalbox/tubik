package com.github.libretube.player

import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.audio.AudioProcessor.AudioFormat
import androidx.media3.common.audio.AudioProcessor.UnhandledAudioFormatException
import androidx.media3.common.audio.BaseAudioProcessor
import androidx.media3.common.util.UnstableApi
import java.nio.ByteBuffer
import java.util.concurrent.atomic.AtomicLong

/**
 * ExoPlayer [BaseAudioProcessor] adapter that bridges direct PCM buffers across a non-blocking SPSC
 * ring-buffer worker thread into native `tubik-dsp` via [MusicRemovalProcessorEngine].
 *
 * Media time is preserved: input the ring cannot take stays unread in the caller's buffer, and
 * Media3 hands it back later, so speech never moves to an earlier output position. Because
 * `DefaultAudioSink` loops until its input is consumed, [MusicRemovalAudioSink] asks
 * [shouldDeferInput] before each buffer; a zero-progress call yields briefly, and a worker that
 * makes no progress for [stallTimeoutMs] switches to Overload Mute that keeps time: the stalled
 * backlog and later input are heard as silence of the same duration until the worker returns.
 */
@Suppress(
    "TooManyFunctions",
) // One processor: ring producer, stall mute and accounting share state.
@OptIn(UnstableApi::class)
class MusicRemovalAudioProcessor(
    private val engine: MusicRemovalProcessorEngine,
    private val isMusicRemovalEnabled: () -> Boolean,
    private val playbackSpeedProvider: () -> Float = { 1.0f },
    private val onOverloadMuteChanged: (Boolean) -> Unit = {},
    ringBufferCapacityHops: Int = DEFAULT_RING_BUFFER_CAPACITY_HOPS,
    private val outputWaitTimeoutMs: Long = DEFAULT_OUTPUT_WAIT_TIMEOUT_MS,
    private val stallTimeoutMs: Long = DEFAULT_STALL_TIMEOUT_MS,
    private val syncTrace: SyncTrace? = null,
) : BaseAudioProcessor() {

    private val effectiveRingCapacity = ringBufferCapacityHops.coerceAtLeast(2)
    private val inputRing = SpscPcmRingBuffer(effectiveRingCapacity, INPUT_SLOT_BYTES)
    private val outputRing =
        SpscPcmRingBuffer(effectiveRingCapacity, NativeWorkerCoordinator.OUTPUT_SLOT_BYTES)
    private val flushGeneration = AtomicLong(0L)
    private val overloadStateLock = Any()

    private val worker: NativeWorkerCoordinator =
        NativeWorkerCoordinator(
            engine = FailClosedEngine(engine),
            inputRing = inputRing,
            outputRing = outputRing,
            flushGeneration = flushGeneration,
            playbackSpeedProvider = playbackSpeedProvider,
            onOverloadChanged = ::syncOverloadMuteForGeneration,
            formatProvider = { inputAudioFormat to outputAudioFormat },
            isActiveCheck = { gen, workerId ->
                worker.workerRunning.get() &&
                    worker.activeWorkerId.get() == workerId &&
                    flushGeneration.get() == gen
            },
            realTimeFactor = syncTrace?.let { RealTimeFactorHistogram() },
        )

    @Volatile private var endOfStreamPending = false
    @Volatile private var lastEnabledState: Boolean? = null

    /** Duration accounting for the current generation (playback thread only). */
    private var account: FrameAccount? = null

    /** Frames the last [queueInput] left unread; an upstream processor holds them meanwhile. */
    private var heldInputFrames = 0

    /** Overload Mute after a worker stall: input becomes silence of the same duration. */
    @Volatile private var stallMuted = false

    private val stallDetector =
        WorkerStallDetector(stallTimeoutMs * NS_PER_MS) { worker.inputProgress.count.get() }

    /** Silence emitted while stall-muted (playback thread), and trace transitions last seen. */
    private var stallSilenceFrames = 0L
    private var tracedFailures = 0L
    private var tracedOverload = false

    /** Input back-pressure seen by the playback thread; never lost media, only retries. */
    val inputPressure = InputPressureCounters()

    @Volatile
    var isMutedForOverload: Boolean = false
        private set

    val isUsingFallbackModel: Boolean
        get() = engine.isUsingFallbackModel

    override fun onConfigure(inputAudioFormat: AudioFormat): AudioFormat {
        if (
            inputAudioFormat.encoding != C.ENCODING_PCM_16BIT &&
                inputAudioFormat.encoding != C.ENCODING_PCM_FLOAT
        ) {
            throw UnhandledAudioFormatException(inputAudioFormat)
        }
        if (inputAudioFormat.channelCount <= 0 || inputAudioFormat.sampleRate <= 0) {
            throw UnhandledAudioFormatException(inputAudioFormat)
        }
        worker.engineConfigured = false
        return if (!isMusicRemovalEnabled()) {
            inputAudioFormat
        } else {
            AudioFormat(NativeMusicRemovalEngine.DEFAULT_SAMPLE_RATE, 1, C.ENCODING_PCM_16BIT)
        }
    }

    override fun queueInput(inputBuffer: ByteBuffer) {
        syncTrace?.let(::traceTransitionsOrSample)
        val isEnabled = isMusicRemovalEnabled()
        when {
            !inputBuffer.hasRemaining() -> heldInputFrames = 0
            isPassthroughReady(isEnabled) -> passThrough(inputBuffer)
            else -> {
                worker.ensureStarted()
                if (stallMuted && !leaveStallMuteIfWorkerIdle()) {
                    consumeAsSilence(inputBuffer, owedFrames = 0L)
                } else {
                    queueToWorker(inputBuffer, isEnabled)
                }
            }
        }
    }

    private fun passThrough(inputBuffer: ByteBuffer) {
        lastEnabledState = false
        heldInputFrames = 0
        clearOverloadMute()
        val outBuffer = replaceOutputBuffer(inputBuffer.remaining())
        outBuffer.put(inputBuffer)
        outBuffer.flip()
    }

    private fun queueToWorker(inputBuffer: ByteBuffer, isEnabled: Boolean) {
        val acceptedFrames = offerToRing(inputBuffer, isEnabled)
        if (acceptedFrames > 0L) {
            worker.unparkWorker()
        } else if (heldInputFrames > 0) {
            onZeroProgress(inputBuffer)
        }
    }

    /**
     * Whether the sink should hand over [inputFrames] more frames later instead of now.
     *
     * `DefaultAudioSink.processBuffers` loops until its input is consumed, so a buffer is only
     * admitted when the ring can take it and whatever an upstream processor still holds, or when
     * output is ready (delivering it is what frees the worker). A stalled worker admits it too:
     * [queueInput] then mutes in time.
     */
    fun shouldDeferInput(inputFrames: Int): Boolean {
        val admitNow =
            stallMuted ||
                !isActive ||
                isPassthroughReady(isMusicRemovalEnabled()) ||
                !outputRing.isEmpty
        return !admitNow && !ringCanTake(inputFrames) && !stallDetector.isStalled()
    }

    /** Whether the ring has slots for [inputFrames] plus what an upstream processor holds. */
    private fun ringCanTake(inputFrames: Int): Boolean {
        val slotFrames = INPUT_SLOT_BYTES / inputAudioFormat.bytesPerFrame.coerceAtLeast(1)
        val needed =
            (slotsFor(heldInputFrames, slotFrames) + slotsFor(inputFrames, slotFrames))
                .coerceAtMost(inputRing.capacity)
        return inputRing.capacity - inputRing.size >= needed
    }

    private fun isPassthroughReady(isEnabled: Boolean): Boolean =
        !isEnabled &&
            lastEnabledState != true &&
            !stallMuted &&
            inputRing.isEmpty &&
            outputRing.isEmpty &&
            !worker.workerInFlight.get() &&
            inputAudioFormat == outputAudioFormat

    /** Offers whole slots until one is refused; returns the frames accepted. */
    private fun offerToRing(inputBuffer: ByteBuffer, isEnabled: Boolean): Long {
        val bytesPerFrame = inputAudioFormat.bytesPerFrame.coerceAtLeast(1)
        val isFloat = inputAudioFormat.encoding == C.ENCODING_PCM_FLOAT
        val maxFramesPerSlot = INPUT_SLOT_BYTES / bytesPerFrame
        val gen = flushGeneration.get()
        var acceptedFrames = 0L
        var ringFull = false

        // A failed offer leaves the rest of the buffer unread: Media3 hands the same buffer back
        // later, so a retry is never lost media and later speech never takes an earlier place.
        while (!ringFull && inputBuffer.remaining() >= bytesPerFrame) {
            val frames = (inputBuffer.remaining() / bytesPerFrame).coerceAtMost(maxFramesPerSlot)
            val bytes = frames * bytesPerFrame
            lastEnabledState = isEnabled
            if (inputRing.offerBytes(inputBuffer, bytes, frames, isFloat, isEnabled, gen)) {
                acceptedFrames += frames
            } else {
                ringFull = true
            }
        }
        heldInputFrames = inputBuffer.remaining() / bytesPerFrame
        account?.addSource(acceptedFrames)
        inputPressure.record(acceptedFrames, ringFull, inputRing.size)
        return acceptedFrames
    }

    /**
     * Nothing fit. Yield briefly for the worker to free a slot; if it has made no progress for the
     * stall timeout, mute in time rather than keep the playback thread in the sink's loop.
     */
    private fun onZeroProgress(inputBuffer: ByteBuffer) {
        if (stallDetector.isStalled()) {
            consumeAsSilence(inputBuffer, owedFrames = enterStallMute())
        } else {
            worker.inputProgress.awaitSpace(ZERO_PROGRESS_WAIT_NS)
        }
    }

    /** Abandons the stalled generation; returns the output frames its accepted media still owe. */
    private fun enterStallMute(): Long {
        val owed = account?.owedOutputFrames ?: 0L
        var notifyMute = false
        synchronized(overloadStateLock) {
            flushGeneration.incrementAndGet()
            stallMuted = true
            if (!isMutedForOverload) {
                isMutedForOverload = true
                notifyMute = true
            }
        }
        if (notifyMute) onOverloadMuteChanged(true)
        traceSnapshot(SyncTrace.Event.STALL_MUTE)
        account?.reset()
        heldInputFrames = 0
        worker.unparkWorker()
        return owed
    }

    /** The worker discarded the stale backlog and is idle: hand it input again. */
    private fun leaveStallMuteIfWorkerIdle(): Boolean {
        val idle =
            inputRing.isEmpty &&
                !worker.workerInFlight.get() &&
                worker.workerHandledFlushGen.get() == flushGeneration.get()
        if (idle) {
            stallMuted = false
            stallDetector.reset()
            traceSnapshot(SyncTrace.Event.STALL_CLEAR)
        }
        return idle
    }

    /** Consumes [inputBuffer] as silence of the same duration, after [owedFrames] more. */
    private fun consumeAsSilence(inputBuffer: ByteBuffer, owedFrames: Long) {
        val inBytesPerFrame = inputAudioFormat.bytesPerFrame.coerceAtLeast(1)
        val inFrames = inputBuffer.remaining() / inBytesPerFrame
        inputBuffer.position(inputBuffer.position() + inFrames * inBytesPerFrame)
        heldInputFrames = 0
        val newFrames =
            account?.addSource(inFrames.toLong())?.also { account?.addOutput(it) }
                ?: inFrames.toLong()
        stallSilenceFrames += owedFrames + newFrames
        val bytes = ((owedFrames + newFrames) * outputAudioFormat.bytesPerFrame).toInt()
        val out = replaceOutputBuffer(bytes)
        while (out.remaining() >= Long.SIZE_BYTES) out.putLong(0L)
        while (out.hasRemaining()) out.put(0)
        out.flip()
    }

    override fun getOutput(): ByteBuffer {
        if (!hasPendingOutput()) {
            offerEndOfStreamMarker()
            if (!stallMuted) worker.awaitOutput(outputWaitTimeoutMs)
            val readySlots = outputRing.size
            if (readySlots > 0) {
                drainOutputRingToBuffer(readySlots)
                worker.unparkWorker()
            }
        }
        return super.getOutput()
    }

    override fun onQueueEndOfStream() {
        traceSnapshot(SyncTrace.Event.END_OF_STREAM)
        endOfStreamPending = true
        offerEndOfStreamMarker()
        worker.unparkWorker()
    }

    override fun isEnded(): Boolean {
        offerEndOfStreamMarker()
        // While stall-muted every input was already heard as silence; the ring holds stale work.
        if (stallMuted) return super.isEnded() && !endOfStreamPending
        val hasPendingWork = !inputRing.isEmpty || worker.workerInFlight.get()
        return super.isEnded() && !endOfStreamPending && !hasPendingWork && outputRing.isEmpty
    }

    @Suppress("DEPRECATION", "OVERRIDE_DEPRECATION")
    override fun onFlush() {
        var notifyClear = false
        synchronized(overloadStateLock) {
            flushGeneration.incrementAndGet()
            // A stalled worker still cannot run after a seek: stay muted until it returns.
            if (isMutedForOverload && !stallMuted) {
                isMutedForOverload = false
                notifyClear = true
            }
        }
        if (notifyClear) onOverloadMuteChanged(false)
        endOfStreamPending = false
        lastEnabledState = null
        heldInputFrames = 0
        stallDetector.reset()
        account =
            if (inputAudioFormat.sampleRate > 0 && outputAudioFormat.sampleRate > 0) {
                FrameAccount(inputAudioFormat.sampleRate, outputAudioFormat.sampleRate)
            } else {
                null
            }
        while (outputRing.discardOne()) {
            // Drain stale pre-seek output immediately on caller thread
        }
        worker.unparkWorker()
        traceSnapshot(SyncTrace.Event.FLUSH)
    }

    override fun onReset() {
        onFlush()
        val workerStopped = worker.stop()
        while (outputRing.discardOne()) {
            // Ensure outputRing is empty after worker exit
        }
        if (workerStopped && worker.workerExecutionLock.tryLock()) {
            try {
                while (inputRing.discardOne()) {
                    // Ensure inputRing is empty after worker exit
                }
            } finally {
                worker.workerExecutionLock.unlock()
            }
        }
        worker.engineConfigured = false
        clearOverloadMute()
        syncTrace?.publish()
    }

    private fun offerEndOfStreamMarker() {
        if (!endOfStreamPending) return
        if (stallMuted) {
            // Nothing is owed: all input since the stall was already heard as silence.
            endOfStreamPending = false
            return
        }
        worker.ensureStarted()
        val isEnabled = isMusicRemovalEnabled()
        if (inputRing.offerEos(isEnabled, flushGeneration.get())) {
            endOfStreamPending = false
            lastEnabledState = isEnabled
            worker.unparkWorker()
        }
    }

    private fun drainOutputRingToBuffer(readySlots: Int) {
        val currentGen = flushGeneration.get()
        var outBuffer: ByteBuffer? = null
        var slotCount = 0
        var stopReading = false
        while (slotCount < readySlots && !stopReading) {
            val slot = outputRing.peekReadSlot()
            if (slot == null) {
                stopReading = true
            } else if (slot.generation != currentGen) {
                outputRing.commitReadSlot()
                slotCount++
            } else {
                val buf =
                    outBuffer
                        ?: replaceOutputBuffer(
                                NativeWorkerCoordinator.OUTPUT_SLOT_BYTES.coerceAtLeast(
                                    slot.validBytes,
                                ),
                            )
                            .also { outBuffer = it }
                if (buf.remaining() < slot.validBytes) {
                    stopReading = true
                } else {
                    slot.buffer.position(0)
                    slot.buffer.limit(slot.validBytes)
                    buf.put(slot.buffer)
                    account?.addOutput(slot.frames.toLong())
                    outputRing.commitReadSlot()
                    slotCount++
                }
            }
        }
        outBuffer?.flip()
    }

    /** Records worker-side transitions as the playback thread sees them, else a due sample. */
    private fun traceTransitionsOrSample(trace: SyncTrace) {
        val failures = worker.output.failures.get()
        when {
            failures != tracedFailures -> {
                tracedFailures = failures
                traceSnapshot(SyncTrace.Event.FAILURE)
            }
            isMutedForOverload != tracedOverload -> {
                tracedOverload = isMutedForOverload
                traceSnapshot(SyncTrace.Event.OVERLOAD)
            }
            trace.isSampleDue() -> traceSnapshot(SyncTrace.Event.SAMPLE)
        }
    }

    /** One diagnostics snapshot (playback thread only, the trace's single writer). */
    private fun traceSnapshot(event: SyncTrace.Event) {
        val trace = syncTrace ?: return
        trace[SyncTrace.Field.GENERATION] = flushGeneration.get()
        trace.setSpeed(playbackSpeedProvider())
        trace[SyncTrace.Field.INPUT_RATE] = inputAudioFormat.sampleRate.toLong()
        trace[SyncTrace.Field.OUTPUT_RATE] = outputAudioFormat.sampleRate.toLong()
        account?.let {
            trace[SyncTrace.Field.SOURCE_FRAMES] = it.sourceFrames
            trace[SyncTrace.Field.DELIVERED_FRAMES] = it.outputFrames
            trace[SyncTrace.Field.OWED_FRAMES] = it.owedOutputFrames
        }
        trace[SyncTrace.Field.QUEUED_INPUT_FRAMES] = inputRing.queuedFrames()
        trace[SyncTrace.Field.QUEUED_OUTPUT_FRAMES] = outputRing.queuedFrames()
        trace[SyncTrace.Field.QUEUED_SLOTS_HIGH_WATER] = inputPressure.queuedSlotsHighWater.toLong()
        trace[SyncTrace.Field.PRESSURE_EPISODES] = inputPressure.pressureEpisodes
        trace[SyncTrace.Field.REJECTED_ATTEMPTS] = inputPressure.rejectedAttempts
        trace[SyncTrace.Field.SILENCE_FRAMES] =
            stallSilenceFrames + worker.output.silenceFrames.get()
        trace[SyncTrace.Field.FAILURES] = worker.output.failures.get()
        trace[SyncTrace.Field.LATENCY_FRAMES] = engine.latencySamples.toLong()
        worker.realTimeFactor?.let(trace::setRealTimeFactor)
        trace[SyncTrace.Field.FLAGS] = traceFlags()
        trace.record(event)
    }

    private fun traceFlags(): Long {
        var flags = 0L
        if (lastEnabledState == true) flags = flags or SyncTrace.FLAG_ENABLED
        if (isMutedForOverload) flags = flags or SyncTrace.FLAG_OVERLOAD_MUTE
        if (stallMuted) flags = flags or SyncTrace.FLAG_STALL_MUTE
        if (engine.isUsingFallbackModel) flags = flags or SyncTrace.FLAG_FALLBACK_MODEL
        return flags
    }

    private fun syncOverloadMuteForGeneration(muted: Boolean, expectedGen: Long, workerId: Long) {
        var changedTo: Boolean? = null
        synchronized(overloadStateLock) {
            val active =
                worker.workerRunning.get() &&
                    worker.activeWorkerId.get() == workerId &&
                    flushGeneration.get() == expectedGen
            if (active && isMutedForOverload != muted) {
                isMutedForOverload = muted
                changedTo = muted
            }
        }
        changedTo?.let(onOverloadMuteChanged)
    }

    private fun clearOverloadMute() {
        var notifyClear = false
        synchronized(overloadStateLock) {
            if (isMutedForOverload) {
                isMutedForOverload = false
                notifyClear = true
            }
        }
        if (notifyClear) onOverloadMuteChanged(false)
    }

    companion object {
        const val DEFAULT_RING_BUFFER_CAPACITY_HOPS = 64
        const val DEFAULT_OUTPUT_WAIT_TIMEOUT_MS = 100L
        const val DEFAULT_STALL_TIMEOUT_MS = 2_000L

        private const val INPUT_SLOT_BYTES = 16_384
        private const val NS_PER_MS = 1_000_000L

        /** Longest a zero-progress [queueInput] waits for the worker to free a slot. */
        private const val ZERO_PROGRESS_WAIT_NS = 1_000_000L

        private fun slotsFor(frames: Int, slotFrames: Int): Int =
            if (frames <= 0) 0 else (frames + slotFrames - 1) / slotFrames
    }
}
