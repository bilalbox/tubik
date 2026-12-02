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
