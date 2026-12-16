package com.github.libretube.player

/**
 * Says whether the Music Removal worker has made no progress for [timeoutNs] while the producer is
 * waiting on it. Called on the playback thread only, and only while input is refused, so a paused
 * player or an idle worker never looks stalled: progress resets the clock.
 */
internal class WorkerStallDetector(
    private val timeoutNs: Long,
    private val clockNs: () -> Long = System::nanoTime,
    private val progress: () -> Long,
) {
    private var mark = NO_MARK
    private var sinceNs = 0L

    fun isStalled(): Boolean {
        val now = clockNs()
        val current = progress()
        if (current != mark) {
            mark = current
            sinceNs = now
            return false
        }
        return now - sinceNs >= timeoutNs
    }

    fun reset() {
        mark = NO_MARK
    }

    private companion object {
        const val NO_MARK = Long.MIN_VALUE
    }
}
