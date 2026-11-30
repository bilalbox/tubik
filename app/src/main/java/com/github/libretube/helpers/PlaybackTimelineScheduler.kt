package com.github.libretube.helpers

import android.os.Handler
import androidx.core.os.postDelayed
import com.github.libretube.api.obj.ChapterSegment
import com.github.libretube.api.obj.Segment
import com.github.libretube.domain.SponsorBlock

interface DelayedTaskScheduler {
    fun schedule(token: String, delayMs: Long, action: () -> Unit)

    fun cancel(token: String)

    fun cancelAll()
}

class HandlerDelayedTaskScheduler(
    private val handler: Handler,
) : DelayedTaskScheduler {
    override fun schedule(token: String, delayMs: Long, action: () -> Unit) {
        handler.postDelayed(delayMs, token, action)
    }

    override fun cancel(token: String) {
        handler.removeCallbacksAndMessages(token)
    }

    override fun cancelAll() {
        handler.removeCallbacksAndMessages(null)
    }
}

class PlaybackTimelineScheduler(
    private val taskScheduler: DelayedTaskScheduler,
) {
    /** Returns the skippable segment at the position and schedules a check at the next boundary. */
    fun evaluateAndScheduleSegments(
        currentPositionMs: Long,
        playbackSpeed: Float,
        isPlaying: Boolean,
        segments: List<Segment>,
        onReschedule: () -> Unit = {},
    ): Segment? {
        taskScheduler.cancel(SEGMENT_TOKEN)
        if (isPlaying) {
            computeNextSegmentCheckDelayMs(currentPositionMs, playbackSpeed, segments)?.let {
                taskScheduler.schedule(SEGMENT_TOKEN, it, onReschedule)
            }
        }
        return getCurrentSegmentForPosition(currentPositionMs, segments)
    }

    fun evaluateAndScheduleChapters(
        currentPositionMs: Long,
        playbackSpeed: Float,
        isPlaying: Boolean,
        isViewAttached: Boolean,
        chapters: List<ChapterSegment>,
        onReschedule: () -> Unit = {},
    ): Int? {
        taskScheduler.cancel(CHAPTER_TOKEN)
        if (chapters.isEmpty()) return null

        val currentIndex = getCurrentChapterIndex(currentPositionMs, chapters)

        if (isPlaying && isViewAttached) {
            val nextDelayMs =
                computeNextChapterCheckDelayMs(
                    currentPositionMs = currentPositionMs,
                    playbackSpeed = playbackSpeed,
                    chapters = chapters,
                )
            if (nextDelayMs != null) {
                taskScheduler.schedule(CHAPTER_TOKEN, nextDelayMs, onReschedule)
            }
        }

        return currentIndex
    }

    fun evaluateAndSchedulePosition(
        currentPositionMs: Long,
        playbackSpeed: Float,
        isPlaying: Boolean,
        isViewActive: Boolean,
        onReschedule: () -> Unit = {},
    ): Long? {
        taskScheduler.cancel(POSITION_TOKEN)
        val nextDelayMs =
            computeNextPositionUpdateDelayMs(
                currentPositionMs = currentPositionMs,
                playbackSpeed = playbackSpeed,
                isPlaying = isPlaying,
                isViewActive = isViewActive,
            )
        if (nextDelayMs != null) {
            taskScheduler.schedule(POSITION_TOKEN, nextDelayMs, onReschedule)
        }
        return nextDelayMs
    }

    fun cancel(token: String) {
        taskScheduler.cancel(token)
    }

    fun cancelAll() {
        taskScheduler.cancelAll()
    }

    private fun getCurrentSegmentForPosition(
        currentPositionMs: Long,
        segments: List<Segment>,
    ): Segment? = segments.firstOrNull { segment ->
        val (segmentStart, segmentEnd) = segment.boundsMs()
        // no button when there is nothing left to skip, e.g. when the segment is at the end of
        // the video
        segment.category != SponsorBlock.HIGHLIGHT_CATEGORY &&
            segmentEnd - currentPositionMs !in 0..END_OF_SEGMENT_GUARD_MS &&
            currentPositionMs in segmentStart until segmentEnd
    }

    private fun computeNextSegmentCheckDelayMs(
        currentPositionMs: Long,
        playbackSpeed: Float,
        segments: List<Segment>,
    ): Long? {
        if (currentPositionMs < 0L) return null

        val nextBoundaryMs =
            segments.mapNotNull { nextSegmentBoundaryMs(it, currentPositionMs) }.minOrNull()

        return nextBoundaryMs?.let { scaleDelayMs(it - currentPositionMs, playbackSpeed) }
    }

    private fun getCurrentChapterIndex(
        currentPositionMs: Long,
        chapters: List<ChapterSegment>,
    ): Int? {
        val currentPositionSeconds = currentPositionMs / MS_PER_SECOND_LONG
        return chapters
            .sortedBy { it.start }
            .indexOfLast { currentPositionSeconds >= it.start }
            .takeIf { it >= 0 }
            ?.takeIf { index ->
                val chapter = chapters[index]
                // remove the video highlight if it's already longer ago than
                // [ChapterSegment.HIGHLIGHT_LENGTH],
                // otherwise the SponsorBlock highlight would be shown from its starting point to
                // the end
                val isWithinMaxHighlightDuration =
                    (currentPositionSeconds - chapter.start) < ChapterSegment.HIGHLIGHT_LENGTH
                !chapter.isHighlight || isWithinMaxHighlightDuration
            }
    }

    private fun computeNextChapterCheckDelayMs(
        currentPositionMs: Long,
        playbackSpeed: Float,
        chapters: List<ChapterSegment>,
    ): Long? {
        if (chapters.isEmpty() || currentPositionMs < 0L) return null

        val nextBoundaryMs =
            chapters
                .asSequence()
                .flatMap { chapter ->
                    val startMs = chapter.start * MS_PER_SECOND_LONG
                    val highlightEndMs =
                        if (chapter.isHighlight) {
                            (chapter.start + ChapterSegment.HIGHLIGHT_LENGTH) * MS_PER_SECOND_LONG
                        } else {
                            null
                        }
                    sequenceOf(startMs, highlightEndMs).filterNotNull()
                }
                .filter { it > currentPositionMs }
                .minOrNull()

        return nextBoundaryMs?.let { scaleDelayMs(it - currentPositionMs, playbackSpeed) }
    }

    private fun computeNextPositionUpdateDelayMs(
        currentPositionMs: Long,
        playbackSpeed: Float,
        isPlaying: Boolean,
        isViewActive: Boolean,
    ): Long? {
        if (!isPlaying || !isViewActive || currentPositionMs < 0L) return null
        val remainderMs = currentPositionMs.mod(MS_PER_SECOND_LONG)
        val mediaMsToNextSecond = MS_PER_SECOND_LONG - remainderMs
        return scaleDelayMs(
                mediaDeltaMs = mediaMsToNextSecond,
                playbackSpeed = playbackSpeed,
                minDelayMs = MIN_POSITION_UPDATE_DELAY_MS,
            )
            .coerceAtMost(MS_PER_SECOND_LONG)
    }

    companion object {
        const val SEGMENT_TOKEN = "sponsorBlockSegmentCheck"
        const val CHAPTER_TOKEN = "chapterBoundaryCheck"
        const val POSITION_TOKEN = "positionUpdateCheck"

        internal const val MS_PER_SECOND = 1000f
        private const val MS_PER_SECOND_LONG = 1000L
        private const val END_OF_SEGMENT_GUARD_MS = 1000L
        internal const val MIN_SCHEDULE_DELAY_MS = 16L
        private const val MIN_POSITION_UPDATE_DELAY_MS = 100L
        internal const val DEFAULT_PLAYBACK_SPEED = 1.0f
    }
}

private fun nextSegmentBoundaryMs(segment: Segment, currentPositionMs: Long): Long? {
    if (segment.category == SponsorBlock.HIGHLIGHT_CATEGORY) return null

    val (startMs, endMs) = segment.boundsMs()
    return when {
        startMs > currentPositionMs -> startMs
        currentPositionMs in startMs until endMs -> endMs
        else -> null
    }
}

private fun Segment.boundsMs(): Pair<Long, Long> {
    val (start, end) = segmentStartAndEnd
    return (start * PlaybackTimelineScheduler.MS_PER_SECOND).toLong() to
        (end * PlaybackTimelineScheduler.MS_PER_SECOND).toLong()
}

private fun scaleDelayMs(
    mediaDeltaMs: Long,
    playbackSpeed: Float,
    minDelayMs: Long = PlaybackTimelineScheduler.MIN_SCHEDULE_DELAY_MS,
): Long {
    val safeSpeed =
        playbackSpeed.takeIf { it > 0f } ?: PlaybackTimelineScheduler.DEFAULT_PLAYBACK_SPEED
    return (mediaDeltaMs / safeSpeed).toLong().coerceAtLeast(minDelayMs)
}
