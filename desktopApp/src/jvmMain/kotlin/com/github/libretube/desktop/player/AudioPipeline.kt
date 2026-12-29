package com.github.libretube.desktop.player

import com.github.libretube.domain.PlaybackPolicy
import com.github.libretube.player.FailClosedEngine
import com.github.libretube.player.FrameAccount
import com.github.libretube.player.MusicRemovalProcessorEngine
import com.github.libretube.player.RealTimeFactorHistogram
import com.github.libretube.player.SyncTrace
import java.nio.ByteBuffer
import java.util.concurrent.ArrayBlockingQueue
import java.util.concurrent.TimeUnit
import java.util.concurrent.locks.ReentrantLock
import kotlin.concurrent.withLock

/**
 * Fail-closed audio path: decoded PCM → (Music Removal DSP | passthrough) → time-stretch → [sink].
 *
 * - With Music Removal on, only DSP output or silence reaches [sink]. A missing library, an
 *   exception, or a DSP that falls behind all produce silence and set [overloadMuted].
 * - At most [maxBufferedFrames] wait between the DSP and the sink; the decoder is held back beyond
 *   that, so turning Music Removal on drops at most that much plus the sink's buffer.
 * - The clock keeps running while the DSP is late; the frames it owes are dropped when it catches
 *   up, so audio stays aligned with video.
 * - The clock subtracts the DSP delay only while processed audio is playing, and accumulates source
 *   time per sink segment at that segment's speed.
 * - Speed is clamped with [PlaybackPolicy.clampPlaybackSpeed] whenever Music Removal is on.
 * - A flush (seek, or switching Music Removal on) first waits briefly for a period the writer has
 *   already handed to the device; one that still lands after the flush is flushed again, so stale
 *   or raw audio is never heard after the call returns.
 */
@Suppress("TooManyFunctions") // Real-time DSP/sink loops share one lock; splitting races clocks.
class AudioPipeline(
    private val sink: PcmSink,
    private val engineFactory: () -> MusicRemovalProcessorEngine?,
    initialMusicRemoval: Boolean,
    private val stretcher: TimeStretcher = SonicTimeStretcher(sink.rate),
    private val ownsEngine: Boolean = true,
    private val periodFrames: Int = sink.rate / PERIODS_PER_SECOND,
    private val lowWaterFrames: Int = sink.rate * LOW_WATER_MS / MS_PER_SECOND,
    private val prebufferFrames: Int = sink.rate * PREBUFFER_MS / MS_PER_SECOND,
    val maxBufferedFrames: Int = sink.rate * MAX_BUFFER_MS / MS_PER_SECOND,
    private val syncTrace: SyncTrace? = desktopSyncTraceOrNull(), // Written under [lock].
) : AutoCloseable {
    private val channels = sink.channels
    private val input = ArrayBlockingQueue<PcmChunk>(INPUT_QUEUE_CAPACITY)
    private val lock = ReentrantLock()
    private val room = lock.newCondition()
    private val writeIdle = lock.newCondition()

    /** A period is inside [PcmSink.write], outside [lock]. */
    private var writeInFlight = false
    private val fifo = FloatArray((maxBufferedFrames + MAX_CHUNK_FRAMES) * channels)
    private var fifoFrames = 0
    private var debtFrames = 0L
    private var generation = 0L
    private var musicRemoval = initialMusicRemoval
    private var lastProcessed = false
    private var started = false
    @Volatile private var engine: MusicRemovalProcessorEngine? = null

    @Volatile private var engineFailed = false
    private var speed = 1.0f

    /** Sink timeline: index of the next frame written, and where delay/speed change. */
    private var writeIndex = 0L
    private var pushIndex = 0L
    private val timeline = SinkTimeline()
    private val realTimeFactor = syncTrace?.let { RealTimeFactorHistogram() }

    @Volatile private var running = true

    @Volatile private var endOfStream = false

    @Volatile
    var overloadMuted = false
        private set

    /** Whether Music Removal could not start at all, rather than falling behind. */
    val musicRemovalUnavailable: Boolean
        get() = engineFailed || engine?.isAvailable == false

    @Volatile
    var silenceFramesWritten = 0L
        private set

    /** Source frames skipped by flushes, so the clock can account for them. */
    @Volatile
    var skippedFrames = 0L
        private set

    /** Effective speed last applied (after the Music Removal cap). */
    @Volatile
    var effectiveSpeed: Float = 1.0f
        private set

    private var latencyFrames = 0
    private var hopFrames = 0
    private var dspOutputSeen = false

    /** Source/output accounting for processed audio (worker thread only). */
    private val dspAccount = FrameAccount(sink.rate.coerceAtLeast(1), sink.rate.coerceAtLeast(1))

    private val worker = Thread(::workLoop, "tubik-audio-dsp").apply { isDaemon = true }
    private val writer = Thread(::writeLoop, "tubik-audio-out").apply { isDaemon = true }

    init {
        // The sink outlives its pipelines and counts on. What it has queued is the last item's.
        startClockAt(0L)
        worker.start()
        writer.start()
    }

    /** Blocks while the pipeline is full (back-pressure for the decoder). */
    fun submit(chunk: PcmChunk) = input.put(chunk)

    fun endOfStream() {
        endOfStream = true
    }

    /**
     * The parent's switch. Turning it on drops every raw frame queued after the DSP and in the sink
     * at once, so none is heard after this returns; the DSP then fades in from silence.
     */
    fun setMusicRemoval(on: Boolean) = lock.withLock {
        if (on && !musicRemoval) {
            awaitWriteIdleLocked()
            generation++
            // Dropped frames are already stretched, so they stand for source time at their speed.
            val dropped = fifoFrames + sink.queuedFrames()
            skippedFrames += timeline.sourceFramesBetween(pushIndex - dropped, pushIndex)
            fifoFrames = 0
            debtFrames = 0
            sink.flush()
            writeIndex = sink.playedFrames()
            pushIndex = writeIndex
            timeline.dropFrom(writeIndex)
            lastProcessed = false
            dspOutputSeen = false
            room.signalAll()
        }
        musicRemoval = on
        speed = PlaybackPolicy.clampPlaybackSpeed(speed, musicRemoval)
        effectiveSpeed = speed
    }

    /** Playback speed; clamped to 1.5× while Music Removal is on. */
    fun setSpeed(requested: Float) = lock.withLock {
        speed = PlaybackPolicy.clampPlaybackSpeed(requested, musicRemoval)
        effectiveSpeed = speed
    }

    /**
     * Drops queued audio for a seek without flipping Music Removal. [sourceFrames] becomes the
     * clock position immediately after the flush (seek target in source frames).
     */
    fun flushForSeek(sourceFrames: Long) = lock.withLock {
        awaitWriteIdleLocked()
        generation++
        input.clear()
        fifoFrames = 0
        debtFrames = 0
        startClockAt(sourceFrames)
        lastProcessed = false
        room.signalAll()
        traceLocked(SyncTrace.Event.FLUSH)
    }

    /** Drops what the sink has queued; what it is given next is heard at [sourceFrames]. */
    private fun startClockAt(sourceFrames: Long) {
        sink.flush()
        writeIndex = sink.playedFrames()
        pushIndex = writeIndex
        timeline.clear()
        skippedFrames = sourceFrames - writeIndex
    }

    /**
     * Position of the audio being heard, in source frames, net of DSP delay.
     *
     * Uses the device playhead when it advances, but never falls behind samples already handed to
     * the sink. Windows SourceDataLine can stall [PcmSink.playedFrames] while [PcmSink.write] still
     * accepts data; video would otherwise freeze after a few seconds of Music Removal silence.
     */
    fun clockFrames(): Long = lock.withLock {
        val device = sink.playedFrames()
        val queued = sink.queuedFrames().toLong().coerceAtLeast(0L)
        val fromWrites = (writeIndex - queued).coerceAtLeast(0L)
        timeline.sourceFramesAt(maxOf(device, fromWrites), skippedFrames)
    }

    val isDone: Boolean
        get() = endOfStream && input.isEmpty() && lock.withLock { fifoFrames == 0 }

    @Suppress("CyclomaticComplexMethod") // Decode→DSP→stretch→FIFO is one critical path.
    private fun workLoop() {
        val outCap = MAX_CHUNK_FRAMES
        val inBuf = directFloatBuffer(outCap * channels)
        val outBuf = directFloatBuffer(outCap * channels)
        val processed = FloatArray(outCap * channels)
        val stretched = FloatArray(outCap * channels)
        var lastGen = -1L
        while (running) {
            val chunk = input.poll(POLL_MS, TimeUnit.MILLISECONDS) ?: continue
            val gen: Long
            val mr: Boolean
            val spd: Float
            var enteredMr = false
            lock.withLock {
                mr = musicRemoval && !chunk.optOut
                // An item boundary into Music Removal fades in; the switch itself flushed already.
                if (mr && !lastProcessed) {
                    engine?.reset()
                    dspAccount.reset()
                    dspOutputSeen = false
                    enteredMr = true
                }
                gen = generation
                spd = speed
            }
            if (gen != lastGen || enteredMr) {
                stretcher.reset()
                lastGen = gen
            }
            if (!mr) {
                overloadMuted = false
                dspOutputSeen = false
            }
            val sourceFrames =
                if (!mr) {
                    chunk.pcm.copyInto(processed, 0, 0, chunk.frames * channels)
                    chunk.frames
                } else {
                    val written = processThroughDsp(chunk, inBuf, outBuf, processed, outCap, spd)
                    padOwedSilence(chunk.frames, written, processed)
                }
            val outFrames =
                if (sourceFrames <= 0) 0
                else stretcher.process(processed, sourceFrames, channels, spd, stretched)
            lock.withLock { pushIfCurrent(gen, mr, spd, stretched, outFrames) }
        }
    }

    private fun pushIfCurrent(
        gen: Long,
        mr: Boolean,
        spd: Float,
        stretched: FloatArray,
        outFrames: Int,
    ) {
        // Wait for room, so the decoder never runs far ahead of what is heard.
        while (running && gen == generation && fifoFrames + outFrames > maxBufferedFrames) {
            room.await(POLL_MS, TimeUnit.MILLISECONDS)
        }
        // Audio produced under an older switch state never reaches the sink.
        if (gen != generation) return
        lastProcessed = mr
        if (outFrames <= 0) return
        val delay = if (mr) latencyFrames else 0
        timeline.mark(pushIndex, delay, spd)
        effectiveSpeed = spd
        pushLocked(stretched, outFrames)
    }

    /** Returns source frames placed in [out]; silence when the DSP is unavailable or fails. */
    @Suppress("LongParameterList") // Direct buffers + scratch mirror the native processBuffer ABI.
    private fun processThroughDsp(
        chunk: PcmChunk,
        inBuf: ByteBuffer,
        outBuf: ByteBuffer,
        out: FloatArray,
        outCap: Int,
        playbackSpeed: Float,
    ): Int {
        val dsp = engineOrNull()
        val written =
            if (dsp == null) {
                -1
            } else {
                runCatching {
                    val startedNs = System.nanoTime()
                    inBuf.clear()
                    inBuf.asFloatBuffer().put(chunk.pcm, 0, chunk.frames * channels)
                    val r =
                        dsp.processBuffer(
                            inBuf,
                            0,
                            chunk.frames,
                            true,
                            outBuf,
                            0,
                            outCap,
                            true,
                            playbackSpeed,
                        )
                    val ns = System.nanoTime() - startedNs
                    realTimeFactor?.recordMedia(ns, chunk.frames, sink.rate, playbackSpeed)
                    if (r.failed) {
                        dsp.reset()
                        -1
                    } else {
                        outBuf.asFloatBuffer().get(out, 0, r.framesWritten * channels)
                        if (r.framesWritten > 0) dspOutputSeen = true
                        overloadMuted = r.isMuted
                        r.framesWritten
                    }
                }
                    .getOrElse {
                        dsp.reset()
                        System.err.println("Music Removal failed, muting: $it")
                        -1
                    }
            }
        if (written >= 0) return written
        overloadMuted = true
        out.fill(0f, 0, chunk.frames * channels)
        return chunk.frames
    }

    /**
     * Keeps DSP output frame-for-frame with the source via [FrameAccount]. A DSP that returns less
     * than it consumed beyond its hop buffering is padded with silence of the owed duration.
     */
    private fun padOwedSilence(inFrames: Int, written: Int, out: FloatArray): Int {
        dspAccount.addSource(inFrames.toLong())
        dspAccount.addOutput(written.toLong())
        val slack = latencyFrames + DSP_SLACK_HOPS * hopFrames
        val maxPad = (inFrames - written).coerceAtLeast(0).toLong()
        val pad = (dspAccount.owedOutputFrames - slack).coerceIn(0L, maxPad).toInt()
        if (pad == 0) return written
        out.fill(0f, written * channels, (written + pad) * channels)
        dspAccount.addOutput(pad.toLong())
        overloadMuted = true
        return written + pad
    }

    private fun engineOrNull(): MusicRemovalProcessorEngine? {
        if (engine == null && !engineFailed) {
            engine =
                runCatching { engineFactory() }
                    .onFailure { System.err.println("Music Removal unavailable: $it") }
                    .getOrNull()
                    ?.let(::FailClosedEngine)
                    ?.also {
                        it.configure(sink.rate, channels, sink.rate, channels, true)
                        latencyFrames = it.latencySamples * sink.rate / it.sampleRate
                        hopFrames = it.hopSize * sink.rate / it.sampleRate
                    }
            engineFailed = engine == null
        }
        return engine
    }

    private fun pushLocked(src: FloatArray, frames: Int) {
        var offset = 0
        var n = frames
        if (debtFrames > 0) {
            val drop = minOf(debtFrames, n.toLong()).toInt()
            debtFrames -= drop
            offset = drop
            n -= drop
        }
        if (n <= 0) return
        src.copyInto(fifo, fifoFrames * channels, offset * channels, (offset + n) * channels)
        fifoFrames += n
        pushIndex += n
    }

    private fun writeLoop() {
        val period = FloatArray(periodFrames * channels)
        while (running) {
            // Never call sink.write under [lock]: SourceDataLine.write blocks when the device
            // buffer is full, which would stall clockFrames() / present and freeze video.
            var gen = 0L
            val frames = lock.withLock {
                prepareWriteLocked(period).also {
                    gen = generation
                    writeInFlight = it > 0
                }
            }
            if (frames > 0) {
                sink.write(period, frames)
                lock.withLock {
                    writeInFlight = false
                    if (gen == generation) writeIndex += frames else dropStaleWriteLocked()
                    writeIdle.signalAll()
                    room.signalAll()
                    if (syncTrace?.isSampleDue() == true) traceLocked(SyncTrace.Event.SAMPLE)
                }
            } else {
                Thread.sleep(WRITE_IDLE_MS)
            }
        }
    }

    private fun traceLocked(event: SyncTrace.Event) {
        val trace = syncTrace ?: return
        trace[SyncTrace.Field.GENERATION] = generation
        trace.setSpeed(speed)
        trace[SyncTrace.Field.OUTPUT_RATE] = sink.rate.toLong()
        trace[SyncTrace.Field.QUEUED_INPUT_FRAMES] = fifoFrames.toLong()
        trace[SyncTrace.Field.QUEUED_OUTPUT_FRAMES] = sink.queuedFrames().toLong()
        trace[SyncTrace.Field.PLAYED_FRAMES] = sink.playedFrames()
        trace[SyncTrace.Field.CLOCK_FRAMES] = clockFrames()
        trace[SyncTrace.Field.SILENCE_FRAMES] = silenceFramesWritten
        trace[SyncTrace.Field.OWED_FRAMES] = debtFrames
        trace[SyncTrace.Field.LATENCY_FRAMES] = latencyFrames.toLong()
        realTimeFactor?.let(trace::setRealTimeFactor)
        trace[SyncTrace.Field.FLAGS] =
            (if (musicRemoval) SyncTrace.FLAG_ENABLED else 0L) or
                (if (overloadMuted) SyncTrace.FLAG_OVERLOAD_MUTE else 0L)
        trace.record(event)
    }

    /** Lets a period already inside [PcmSink.write] land before a flush; bounded. */
    private fun awaitWriteIdleLocked() {
        var remainingNs = TimeUnit.MILLISECONDS.toNanos(WRITE_IDLE_WAIT_MS)
        while (writeInFlight && running && remainingNs > 0L) {
            remainingNs = writeIdle.awaitNanos(remainingNs)
        }
    }

    /**
     * A period from before a flush reached the device after it (the bounded wait ran out): flush
     * again so it is never heard, and keep the clock where the flush put it.
     */
    private fun dropStaleWriteLocked() {
        sink.flush()
        val played = sink.playedFrames()
        skippedFrames -= played - writeIndex
        writeIndex = played
        pushIndex = writeIndex + fifoFrames
    }

    /** Copies the next period into [period]; returns frames to write (0 if none). */
    private fun prepareWriteLocked(period: FloatArray): Int {
        if (!started) {
            // Start on silence once PCM is queued so A/V does not freeze during DSP warm-up.
            started =
                fifoFrames >= minOf(prebufferFrames, maxBufferedFrames) ||
                    (endOfStream && input.isEmpty()) ||
                    (musicRemoval && input.isNotEmpty())
        }
        val frames =
            when {
                !started || sink.queuedFrames() >= lowWaterFrames -> 0
                fifoFrames >= periodFrames || drainingTail() -> {
                    val n = minOf(periodFrames, fifoFrames)
                    fifo.copyInto(period, 0, 0, n * channels)
                    fifo.copyInto(fifo, 0, n * channels, fifoFrames * channels)
                    fifoFrames -= n
                    n
                }
                input.isNotEmpty() && (lastProcessed || musicRemoval) ->
                    fillSilencePeriodLocked(period)
                // Decoder starving (network): let the clock pause.
                else -> 0
            }
        return frames
    }

    private fun fillSilencePeriodLocked(period: FloatArray): Int {
        // Decoder ahead / DSP late or still warming up: keep the clock running on silence.
        period.fill(0f)
        pushIndex += periodFrames - fifoFrames
        silenceFramesWritten += periodFrames
        debtFrames += periodFrames - fifoFrames
        fifoFrames = 0
        if (dspOutputSeen || engineFailed) {
            overloadMuted = true
        }
        return periodFrames
    }

    private fun drainingTail(): Boolean = endOfStream && input.isEmpty() && fifoFrames > 0

    override fun close() {
        running = false
        lock.withLock { room.signalAll() }
        worker.join(THREAD_JOIN_MS)
        writer.join(THREAD_JOIN_MS)
        if (ownsEngine) engine?.close()
        syncTrace?.publish()
        // [sink] is owned by the caller (shared across seeks/items on desktop).
    }

    private companion object {
        const val MAX_CHUNK_FRAMES = 1 shl 16
        const val DSP_SLACK_HOPS = 2
        const val PERIODS_PER_SECOND = 50
        const val LOW_WATER_MS = 60
        const val PREBUFFER_MS = 200
        const val MAX_BUFFER_MS = 500
        const val MS_PER_SECOND = 1_000
        const val INPUT_QUEUE_CAPACITY = 8
        const val POLL_MS = 20L
        const val WRITE_IDLE_MS = 2L
        const val THREAD_JOIN_MS = 500L
        const val WRITE_IDLE_WAIT_MS = 200L
    }
}
