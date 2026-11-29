package com.github.libretube.constants

/**
 * Shared watched-state thresholds and predicate.
 *
 * A video is watched when at most [ABSOLUTE_WATCHED_THRESHOLD] seconds are left after at least
 * [RELATIVE_WATCHED_THRESHOLD] of it was watched, or when at most
 * [RELATIVE_REMAINING_WATCHED_THRESHOLD] of it is left. The watch history page query in
 * `WatchHistoryDao` repeats this rule in SQL and must stay in step with it.
 */
object WatchedRule {
    private const val MS_PER_SECOND = 1000L

    /** Can only mark as watched if less than 60s remaining. */
    const val ABSOLUTE_WATCHED_THRESHOLD = 60.0f

    /** Can only mark as watched if at least 75% watched. */
    const val RELATIVE_WATCHED_THRESHOLD = 0.75f

    /** Also watched when at most 5% is left, so long talks with a long outro count as watched. */
    const val RELATIVE_REMAINING_WATCHED_THRESHOLD = 0.05f

    fun isVideoWatched(positionMillis: Long, durationSeconds: Long?): Boolean {
        if (durationSeconds == null || durationSeconds <= 0) return false

        val progress = positionMillis / MS_PER_SECOND
        val remaining = durationSeconds - progress

        val nearEnd =
            remaining <= ABSOLUTE_WATCHED_THRESHOLD &&
                progress >= RELATIVE_WATCHED_THRESHOLD * durationSeconds
        return nearEnd || remaining <= RELATIVE_REMAINING_WATCHED_THRESHOLD * durationSeconds
    }
}
