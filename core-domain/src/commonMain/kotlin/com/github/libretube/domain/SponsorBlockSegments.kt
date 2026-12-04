package com.github.libretube.domain

import com.github.libretube.api.obj.Segment

/**
 * Pure SponsorBlock timeline rules shared by Android and desktop: which segment is skippable at a
 * position, and when the next boundary falls. Scheduling (Handler / coroutines) stays at the call
 * site.
 */
object SponsorBlockSegments {
    const val EndOfSegmentGuardMs = 1_000L
    const val MsPerSecond = 1_000f

    /** The skippable segment containing [positionMs], or null when nothing should offer Skip. */
    fun currentSkippable(positionMs: Long, segments: List<Segment>): Segment? =
        segments.firstOrNull { segment ->
            val (startMs, endMs) = boundsMs(segment)
            segment.category != SponsorBlock.HIGHLIGHT_CATEGORY &&
                endMs - positionMs !in 0..EndOfSegmentGuardMs &&
                positionMs in startMs until endMs
        }

    /** Next start or end boundary after [positionMs], or null when none remain. */
    fun nextBoundaryMs(positionMs: Long, segments: List<Segment>): Long? =
        segments.mapNotNull { nextBoundaryMs(it, positionMs) }.minOrNull()

    fun boundsMs(segment: Segment): Pair<Long, Long> {
        val start = segment.segmentStartAndEnd.first
        val end = segment.segmentStartAndEnd.second
        return (start * MsPerSecond).toLong() to (end * MsPerSecond).toLong()
    }

    private fun nextBoundaryMs(segment: Segment, positionMs: Long): Long? {
        if (segment.category == SponsorBlock.HIGHLIGHT_CATEGORY) return null
        val (startMs, endMs) = boundsMs(segment)
        return when {
            startMs > positionMs -> startMs
            positionMs in startMs until endMs -> endMs
            else -> null
        }
    }
}
