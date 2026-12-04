package spike

import com.github.libretube.player.MusicRemovalProcessorEngine
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.concurrent.ArrayBlockingQueue
import java.util.concurrent.TimeUnit
import javax.sound.sampled.AudioFormat
import javax.sound.sampled.AudioSystem
import javax.sound.sampled.SourceDataLine

/** The only place audio leaves the app. Interleaved float in [-1, 1]. */
interface PcmSink {
    val rate: Int
    val channels: Int

    /** Frames written but not yet played. */
    fun queuedFrames(): Int

    /** Never blocks: callers only write when [queuedFrames] is below their low-water mark. */
    fun write(samples: FloatArray, frames: Int)

    /** Drops everything queued. */
    fun flush()

    fun playedFrames(): Long

    fun close() {}
}

class JavaSoundSink(override val rate: Int = 48_000, override val channels: Int = 2) : PcmSink {
    private val line: SourceDataLine
    private val bytesPerFrame = 2 * channels
    private var bytes = ByteArray(0)

    init {
        val format = AudioFormat(rate.toFloat(), 16, channels, true, false)
        line = AudioSystem.getSourceDataLine(format)
        line.open(format, rate * bytesPerFrame / 4) // 250 ms
        line.start()
    }

    override fun queuedFrames() = (line.bufferSize - line.available()) / bytesPerFrame

    override fun write(samples: FloatArray, frames: Int) {
        val n = frames * channels
        if (bytes.size < n * 2) bytes = ByteArray(n * 2)
        for (i in 0 until n) {
            val s = (samples[i].coerceIn(-1f, 1f) * Short.MAX_VALUE).toInt()
            bytes[2 * i] = s.toByte()
            bytes[2 * i + 1] = (s shr 8).toByte()
        }
        line.write(bytes, 0, n * 2)
    }

    override fun flush() = line.flush()

    override fun playedFrames() = line.longFramePosition

    override fun close() {
        line.stop()
        line.close()
    }
}

/** Decoded audio of one item. [optOut] is the item's Channel Opt-Out, fixed when it was decoded. */
class PcmChunk(val pcm: FloatArray, val frames: Int, val optOut: Boolean)

/**
 * Fail-closed audio path: decoded PCM → (Music Removal DSP | passthrough) → [sink].
 *
 * - With Music Removal on, only DSP output or silence reaches [sink]. A missing library, an
 *   exception, or a DSP that falls behind all produce silence and set [overloadMuted].
 * - At most [maxBufferedFrames] wait between the DSP and the sink; the decoder is held back beyond
 *   that, so turning Music Removal on drops at most that much plus the sink's buffer.
 * - The clock keeps running while the DSP is late; the frames it owes are dropped when it catches
 *   up, so audio stays aligned with video.
 * - The clock subtracts the DSP delay only while processed audio is playing.
 */
class AudioPipeline(
    private val sink: PcmSink,
    private val engineFactory: () -> MusicRemovalProcessorEngine?,
    initialMusicRemoval: Boolean,
    private val periodFrames: Int = sink.rate / 50, // 20 ms
    private val lowWaterFrames: Int = sink.rate * 6 / 100, // 60 ms
    private val prebufferFrames: Int = sink.rate / 5, // 200 ms
    val maxBufferedFrames: Int = sink.rate / 2, // 500 ms
) : AutoCloseable {
    private val channels = sink.channels
    private val input = ArrayBlockingQueue<PcmChunk>(8)
    private val lock = Object()
    private val fifo = FloatArray((maxBufferedFrames + MAX_CHUNK_FRAMES) * channels)
    private var fifoFrames = 0
    private var debtFrames = 0L
    private var generation = 0L
    private var musicRemoval = initialMusicRemoval
    private var lastProcessed = false
    private var started = false
    private var engine: MusicRemovalProcessorEngine? = null
    private var engineFailed = false

    /** Sink timeline: index of the next frame written, and where the DSP delay changes. */
    private var writeIndex = 0L
    private var pushIndex = 0L
    private val segments = ArrayDeque<Pair<Long, Int>>() // (first sink frame, delay frames)

    @Volatile private var running = true

    @Volatile private var endOfStream = false

    @Volatile
    var overloadMuted = false
        private set

    @Volatile
    var silenceFramesWritten = 0L
        private set

    /** Source frames skipped by flushes, so the clock can account for them. */
    @Volatile
    var skippedFrames = 0L
        private set

    private var latencyFrames = 0

    private val worker = Thread(::workLoop, "tubik-audio-dsp").apply { isDaemon = true }
    private val writer = Thread(::writeLoop, "tubik-audio-out").apply { isDaemon = true }

    init {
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
    fun setMusicRemoval(on: Boolean) =
        synchronized(lock) {
            if (on && !musicRemoval) {
                generation++
                skippedFrames += fifoFrames + sink.queuedFrames()
                fifoFrames = 0
                debtFrames = 0
                sink.flush()
                writeIndex = sink.playedFrames()
                pushIndex = writeIndex
                segments.removeAll { it.first >= writeIndex }
                lastProcessed = false
                lock.notifyAll()
            }
            musicRemoval = on
        }

    /** Position of the audio being heard, in source frames, net of DSP delay. */
    fun clockFrames(): Long =
        synchronized(lock) {
            val played = sink.playedFrames()
            while (segments.size > 1 && segments[1].first <= played) segments.removeFirst()
            played + skippedFrames - (segments.firstOrNull()?.second ?: 0)
        }

    val isDone: Boolean
        get() = endOfStream && input.isEmpty() && synchronized(lock) { fifoFrames == 0 }

    private fun workLoop() {
        val outCap = 1 shl 16
        val inBuf = ByteBuffer.allocateDirect(outCap * channels * 4).order(ByteOrder.nativeOrder())
        val outBuf = ByteBuffer.allocateDirect(outCap * channels * 4).order(ByteOrder.nativeOrder())
        val out = FloatArray(outCap * channels)
        while (running) {
            val chunk = input.poll(20, TimeUnit.MILLISECONDS) ?: continue
            val gen: Long
            val mr: Boolean
            synchronized(lock) {
                mr = musicRemoval && !chunk.optOut
                // An item boundary into Music Removal fades in; the switch itself flushed already.
                if (mr && !lastProcessed) engine?.reset()
                gen = generation
            }
            if (!mr) overloadMuted = false
            val frames =
                if (!mr) {
                    chunk.pcm.copyInto(out, 0, 0, chunk.frames * channels)
                    chunk.frames
                } else {
                    process(chunk, inBuf, outBuf, out, outCap)
                }
            synchronized(lock) {
                // Wait for room, so the decoder never runs far ahead of what is heard.
                while (running && gen == generation && fifoFrames + frames > maxBufferedFrames) {
                    lock.wait(20)
                }
                // Audio produced under an older switch state never reaches the sink.
                if (gen == generation) {
                    val delay = if (mr) latencyFrames else 0
                    if (segments.lastOrNull()?.second != delay) segments.addLast(pushIndex to delay)
                    lastProcessed = mr
                    pushLocked(out, frames)
                }
            }
        }
    }

    /** Returns frames placed in [out]; silence when the DSP is unavailable or fails. */
    private fun process(
        chunk: PcmChunk,
        inBuf: ByteBuffer,
        outBuf: ByteBuffer,
        out: FloatArray,
        outCap: Int,
    ): Int {
        val dsp = engineOrNull()
        val written =
            if (dsp == null) {
                -1
            } else {
                runCatching {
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
                            1.0f,
                        )
                    outBuf.asFloatBuffer().get(out, 0, r.framesWritten * channels)
                    overloadMuted = r.isMuted
                    r.framesWritten
                }
                    .getOrElse {
                        System.err.println("Music Removal failed, muting: $it")
                        -1
                    }
            }
        if (written >= 0) return written
        overloadMuted = true
        out.fill(0f, 0, chunk.frames * channels)
        return chunk.frames
    }

    private fun engineOrNull(): MusicRemovalProcessorEngine? {
        if (engine == null && !engineFailed) {
            engine =
                runCatching { engineFactory() }
                    .onFailure { System.err.println("Music Removal unavailable: $it") }
                    .getOrNull()
                    ?.also {
                        it.configure(sink.rate, channels, sink.rate, channels, true)
                        latencyFrames = it.latencySamples * sink.rate / it.sampleRate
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
            synchronized(lock) { writeOnceLocked(period) }
            Thread.sleep(2)
        }
    }

    private fun writeOnceLocked(period: FloatArray) {
        if (!started) {
            started =
                fifoFrames >= minOf(prebufferFrames, maxBufferedFrames) ||
                    (endOfStream && input.isEmpty())
            if (!started) return
        }
        if (sink.queuedFrames() >= lowWaterFrames) return
        if (fifoFrames >= periodFrames || (endOfStream && input.isEmpty() && fifoFrames > 0)) {
            val n = minOf(periodFrames, fifoFrames)
            fifo.copyInto(period, 0, 0, n * channels)
            fifo.copyInto(fifo, 0, n * channels, fifoFrames * channels)
            fifoFrames -= n
            sink.write(period, n)
            writeIndex += n
            lock.notifyAll()
        } else if (input.isNotEmpty() && lastProcessed) {
            // The decoder is ahead but the DSP is late: keep the clock running on silence.
            period.fill(0f)
            sink.write(period, periodFrames)
            writeIndex += periodFrames
            pushIndex += periodFrames - fifoFrames
            silenceFramesWritten += periodFrames
            debtFrames += periodFrames - fifoFrames
            fifoFrames = 0
            overloadMuted = true
            lock.notifyAll()
        }
        // Otherwise the decoder is starving (network): let the clock pause.
    }

    override fun close() {
        running = false
        synchronized(lock) { lock.notifyAll() }
        worker.join(500)
        writer.join(500)
        engine?.close()
        sink.close()
    }

    private companion object {
        const val MAX_CHUNK_FRAMES = 1 shl 16
    }
}
