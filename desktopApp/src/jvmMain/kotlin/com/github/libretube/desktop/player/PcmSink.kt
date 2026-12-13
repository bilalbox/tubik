package com.github.libretube.desktop.player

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

    /** Halts output and [playedFrames] without dropping queued audio; resumes where it froze. */
    fun setPaused(paused: Boolean) {}

    fun close() {}
}

class JavaSoundSink(override val rate: Int = 48_000, override val channels: Int = 2) : PcmSink {
    private val line: SourceDataLine
    private val bytesPerFrame = SHORT_BYTES * channels
    private var bytes = ByteArray(0)

    init {
        val format = AudioFormat(rate.toFloat(), SAMPLE_BITS, channels, true, false)
        line = AudioSystem.getSourceDataLine(format)
        line.open(format, rate * bytesPerFrame / BUFFER_FRACTION_OF_SECOND) // 250 ms
        line.start()
    }

    override fun queuedFrames() = (line.bufferSize - line.available()) / bytesPerFrame

    override fun write(samples: FloatArray, frames: Int) {
        val n = frames * channels
        if (bytes.size < n * SHORT_BYTES) bytes = ByteArray(n * SHORT_BYTES)
        for (i in 0 until n) {
            val s = (samples[i].coerceIn(-1f, 1f) * Short.MAX_VALUE).toInt()
            bytes[SHORT_BYTES * i] = s.toByte()
            bytes[SHORT_BYTES * i + 1] = (s shr HIGH_BYTE_SHIFT).toByte()
        }
        line.write(bytes, 0, n * SHORT_BYTES)
    }

    override fun flush() = line.flush()

    override fun playedFrames() = line.longFramePosition

    // stop() keeps the line's buffer and frame position; the queued audio plays on start().
    override fun setPaused(paused: Boolean) = if (paused) line.stop() else line.start()

    override fun close() {
        line.stop()
        line.close()
    }

    private companion object {
        const val SAMPLE_BITS = 16
        const val SHORT_BYTES = 2
        const val HIGH_BYTE_SHIFT = 8
        const val BUFFER_FRACTION_OF_SECOND = 4
    }
}

/**
 * Opens a real [JavaSoundSink], or [ClockOnlySink] when the host has no playback line (CI /
 * headless). Interactive desktop must get device output; clock-only is silence by design.
 */
fun createDesktopPcmSink(): PcmSink = runCatching {
    JavaSoundSink()
}
    .onFailure { System.err.println("audio device unavailable, using clock-only sink: $it") }
    .getOrElse { ClockOnlySink() }

/**
 * Defers [factory] (e.g. OS audio device probing/opening) until playback actually starts, so
 * constructing a player during app startup touches zero audio hardware.
 */
class LazyPcmSink(
    private val factory: () -> PcmSink,
    override val rate: Int = DEFAULT_RATE,
    override val channels: Int = DEFAULT_CHANNELS,
) : PcmSink {
    @Volatile private var delegate: PcmSink? = null
    private val initLock = Any()

    val isInitialized: Boolean
        get() = delegate != null

    private fun getOrInit(): PcmSink =
        delegate ?: synchronized(initLock) { delegate ?: factory().also { delegate = it } }

    override fun queuedFrames(): Int = delegate?.queuedFrames() ?: 0

    override fun write(samples: FloatArray, frames: Int) = getOrInit().write(samples, frames)

    override fun flush() {
        delegate?.flush()
    }

    override fun playedFrames(): Long = delegate?.playedFrames() ?: 0L

    override fun setPaused(paused: Boolean) {
        if (!paused) {
            getOrInit().setPaused(false)
        } else {
            delegate?.setPaused(true)
        }
    }

    override fun close() {
        synchronized(initLock) {
            delegate?.close()
            delegate = null
        }
    }

    private companion object {
        const val DEFAULT_RATE = 48_000
        const val DEFAULT_CHANNELS = 2
    }
}

/** Keeps time with no device output — for CI and hosts without a sound card. */
class ClockOnlySink(override val rate: Int = 48_000, override val channels: Int = 2) : PcmSink {
    private var written = 0L
    private var startNs = 0L
    private var base = 0L
    private var pausedAt = NOT_PAUSED

    @Synchronized
    private fun played(): Long {
        val result =
            if (pausedAt != NOT_PAUSED) {
                pausedAt
            } else if (startNs == 0L) {
                0L
            } else {
                val p = base + ((System.nanoTime() - startNs) / 1e9 * rate).toLong()
                if (p >= written) {
                    base = written
                    startNs = System.nanoTime()
                    written
                } else {
                    p
                }
            }
        return result
    }

    override fun queuedFrames() = (written - played()).toInt()

    @Synchronized
    override fun write(samples: FloatArray, frames: Int) {
        if (startNs == 0L) startNs = System.nanoTime()
        written += frames
    }

    @Synchronized
    override fun flush() {
        written = played()
    }

    @Synchronized
    override fun setPaused(paused: Boolean) {
        if (paused) {
            if (pausedAt == NOT_PAUSED) pausedAt = played()
        } else if (pausedAt != NOT_PAUSED) {
            base = pausedAt
            if (startNs != 0L) startNs = System.nanoTime()
            pausedAt = NOT_PAUSED
        }
    }

    override fun playedFrames() = played()

    private companion object {
        const val NOT_PAUSED = -1L
    }
}

/** Scales samples by [gain] (and silence when [muted]) before the device sink. */
class VolumeGainSink(private val inner: PcmSink) : PcmSink {
    override val rate: Int
        get() = inner.rate

    override val channels: Int
        get() = inner.channels

    @Volatile var gain: Float = 1f

    @Volatile var muted: Boolean = false

    private var scratch = FloatArray(0)

    override fun queuedFrames() = inner.queuedFrames()

    override fun write(samples: FloatArray, frames: Int) {
        val n = frames * channels
        val g = gain
        when {
            muted || g <= 0f -> {
                val buf = ensureScratch(n)
                buf.fill(0f, 0, n)
                inner.write(buf, frames)
            }
            g == 1f -> inner.write(samples, frames)
            else -> {
                val buf = ensureScratch(n)
                for (i in 0 until n) buf[i] = samples[i] * g
                inner.write(buf, frames)
            }
        }
    }

    private fun ensureScratch(n: Int): FloatArray {
        if (scratch.size < n) scratch = FloatArray(n)
        return scratch
    }

    override fun flush() = inner.flush()

    override fun playedFrames() = inner.playedFrames()

    override fun setPaused(paused: Boolean) = inner.setPaused(paused)

    override fun close() = inner.close()
}

/** Freezes [playedFrames] while paused so the A/V clock stops without a flush. */
class PauseableSink(private val inner: PcmSink) : PcmSink {
    override val rate: Int
        get() = inner.rate

    override val channels: Int
        get() = inner.channels

    @Volatile private var paused = false
    private var frozenPlayed = 0L

    @Synchronized
    fun pause() {
        if (paused) return
        inner.setPaused(true)
        frozenPlayed = inner.playedFrames()
        paused = true
    }

    @Synchronized
    fun resume() {
        if (!paused) return
        inner.setPaused(false)
        paused = false
    }

    override fun setPaused(paused: Boolean) = if (paused) pause() else resume()

    val isPaused: Boolean
        get() = paused

    // Report a full buffer so the pipeline writer stops consuming while paused.
    override fun queuedFrames() = if (paused) inner.rate else inner.queuedFrames()

    override fun write(samples: FloatArray, frames: Int) {
        if (!paused) inner.write(samples, frames)
    }

    override fun flush() = inner.flush()

    override fun playedFrames() = if (paused) frozenPlayed else inner.playedFrames()

    override fun close() = inner.close()
}
