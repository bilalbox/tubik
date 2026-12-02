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
 * - The clock keeps running while the DSP is late; the frames it owes are dropped when it catches
 *   up, so audio stays aligned with video.
 * - Turning Music Removal on drops queued raw audio (pipeline and sink), then the DSP fades in.
 */
class AudioPipeline(
    private val sink: PcmSink,
    private val engineFactory: () -> MusicRemovalProcessorEngine?,
    private val musicRemovalOn: () -> Boolean,
    private val periodFrames: Int = sink.rate / 50, // 20 ms
    private val lowWaterFrames: Int = sink.rate * 6 / 100, // 60 ms
    private val prebufferFrames: Int = sink.rate / 5, // 200 ms
) : AutoCloseable {
    private val channels = sink.channels
    private val input = ArrayBlockingQueue<PcmChunk>(32)
    private val lock = Object()
    private var fifo = FloatArray(sink.rate * channels * 4)
    private var fifoFrames = 0
    private var debtFrames = 0L
    private var generation = 0L
    private var lastMusicRemoval = false
    private var lastGlobal = false
    private var started = false
    private var engine: MusicRemovalProcessorEngine? = null
    private var engineFailed = false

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

    @Volatile
    var latencyFrames = 0
        private set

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

    /** Position of the audio being heard, in source frames, net of DSP delay. */
    fun clockFrames(): Long = sink.playedFrames() + skippedFrames - latencyFrames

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
                val global = musicRemovalOn()
                mr = global && !chunk.optOut
                // Raw audio queued while the switch was off must not be heard once it is on. An
                // opted-out item's own audio may finish; the next item only fades in.
                if (global && !lastGlobal) startMusicRemovalLocked()
                else if (mr && !lastMusicRemoval) engine?.reset()
                lastGlobal = global
                lastMusicRemoval = mr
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
                // Audio produced under an older switch state never reaches the sink.
                if (gen == generation) pushLocked(out, frames)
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

    private fun startMusicRemovalLocked() {
        generation++
        skippedFrames += fifoFrames + sink.queuedFrames()
        fifoFrames = 0
        debtFrames = 0
        sink.flush()
        engine?.reset()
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
        val need = (fifoFrames + n) * channels
        if (need > fifo.size) fifo = fifo.copyOf(maxOf(need, fifo.size * 2))
        src.copyInto(fifo, fifoFrames * channels, offset * channels, (offset + n) * channels)
        fifoFrames += n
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
            started = fifoFrames >= prebufferFrames || (endOfStream && input.isEmpty())
            if (!started) return
        }
        if (sink.queuedFrames() >= lowWaterFrames) return
        if (fifoFrames >= periodFrames || (endOfStream && input.isEmpty() && fifoFrames > 0)) {
            val n = minOf(periodFrames, fifoFrames)
            fifo.copyInto(period, 0, 0, n * channels)
            fifo.copyInto(fifo, 0, n * channels, fifoFrames * channels)
            fifoFrames -= n
            sink.write(period, n)
        } else if (input.isNotEmpty() && lastMusicRemoval) {
            // The decoder is ahead but the DSP is late: keep the clock running on silence.
            period.fill(0f)
            sink.write(period, periodFrames)
            silenceFramesWritten += periodFrames
            debtFrames += periodFrames - fifoFrames
            fifoFrames = 0
            overloadMuted = true
        }
        // Otherwise the decoder is starving (network): let the clock pause.
    }

    override fun close() {
        running = false
        worker.join(500)
        writer.join(500)
        engine?.close()
        sink.close()
    }
}
