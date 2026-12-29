package com.github.libretube.desktop.player

import java.io.IOException
import org.bytedeco.javacv.FFmpegFrameGrabber

/**
 * FFmpeg reads HLS by itself, and reports a lost connection as the end of the stream. Whether it is
 * one is told by how much was read. The end of a live stream isn't known, so it always counts as
 * lost: opening it again shows whether it goes on.
 */
internal class HlsStream(
    private val grabber: FFmpegFrameGrabber,
    private val durationMs: Long,
) : ManagedMediaStream {
    /** Only of use once [grabber] has nothing more to give. */
    override val failure: IOException?
        get() {
            val readMs = grabber.timestamp / US_PER_MS
            val isOver = durationMs > 0L && readMs >= durationMs - TOLERANCE_MS
            return if (isOver) null else IOException("HLS broke off at $readMs of $durationMs ms")
        }

    /** The grabber holds the connection. */
    override fun close() = Unit

    private companion object {
        const val US_PER_MS = 1_000L

        /** Durations are rounded, and sound and picture rarely end together. */
        const val TOLERANCE_MS = 5_000L
    }
}
