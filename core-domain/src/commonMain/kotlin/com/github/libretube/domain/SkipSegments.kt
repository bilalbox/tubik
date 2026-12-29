package com.github.libretube.domain

import com.github.libretube.api.obj.Segment

/**
 * What SponsorBlock knows about one video, and what of it can be skipped. Every skippable segment
 * gets a Skip button, and nothing is skipped by itself.
 *
 * @property isOn the user's switch, which is on again with each new video
 */
data class SkipSegments(
    val videoId: String? = null,
    private val segments: List<Segment> = emptyList(),
    val isOn: Boolean = true,
) {
    /** The segments that can be skipped, in milliseconds. */
    val ranges: List<LongRange> =
        segments.filter { it.actionType == Segment.TYPE_SKIP }.map { it.startMillis..it.endMillis }

    /** The switch, or null if there is nothing it could be for. */
    val switch: Boolean?
        get() = isOn.takeIf { ranges.isNotEmpty() }

    /** What the whole video is, such as an ad; null if nothing. */
    val label: String?
        get() = segments.firstOrNull { it.actionType == Segment.TYPE_FULL }?.category

    /** The point of interest, or null if there is none. */
    val highlightMillis: Long?
        get() = segments.firstOrNull { it.actionType == Segment.TYPE_HIGHLIGHT }?.startMillis

    /** Keeps everything if it is the same video, which may only be loaded again. */
    fun forVideo(videoId: String): SkipSegments =
        if (videoId == this.videoId) this else SkipSegments(videoId)

    fun loaded(segments: List<Segment>): SkipSegments = copy(segments = segments)

    fun toggled(): SkipSegments = copy(isOn = !isOn)

    /** Where Skip leads to, or null if there is nothing to skip, or almost nothing left. */
    fun skipTarget(positionMillis: Long): Long? =
        ranges
            .takeIf { isOn }
            ?.firstOrNull { positionMillis in it && it.last - positionMillis > EndGuardMillis }
            ?.last

    /** When a segment begins or ends next, or null if none does. */
    fun nextChange(positionMillis: Long): Long? =
        ranges.flatMap { listOf(it.first, it.last) }.filter { it > positionMillis }.minOrNull()

    /** How long the video is without the segments, or null if there are none. */
    fun shortened(durationMillis: Long): Long? {
        var end = 0L
        var skipped = 0L
        // they may overlap
        for (range in ranges.sortedBy { it.first }) {
            val last = range.last.coerceAtMost(durationMillis)
            skipped += (last - maxOf(range.first, end)).coerceAtLeast(0L)
            end = maxOf(end, last)
        }
        return (durationMillis - skipped).takeIf { skipped > 0L }
    }

    private companion object {
        const val EndGuardMillis = 1_000L
        const val MillisPerSecond = 1_000f

        val Segment.startMillis: Long
            get() = (segmentStartAndEnd.first * MillisPerSecond).toLong()

        val Segment.endMillis: Long
            get() = (segmentStartAndEnd.second * MillisPerSecond).toLong()
    }
}
