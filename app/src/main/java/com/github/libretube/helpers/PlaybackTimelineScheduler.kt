package com.github.libretube.helpers

import android.os.Handler
import androidx.core.os.postDelayed
import com.github.libretube.api.obj.ChapterSegment
import com.github.libretube.domain.SkipSegments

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
    /** Returns where Skip leads to at the position, and schedules a check at the next change. */
    fun evaluateAndScheduleSegments(
        currentPositionMs: Long,
        playbackSpeed: Float,
        isPlaying: Boolean,
        segments: SkipSegments,
        onReschedule: () -> Unit = {},
    ): Long? {
        taskScheduler.cancel(SEGMENT_TOKEN)
        if (isPlaying) {
            segments.nextChange(currentPositionMs)?.let {
                val delayMs = scaleDelayMs(it - currentPositionMs, playbackSpeed)
                taskScheduler.schedule(SEGMENT_TOKEN, delayMs, onReschedule)
            }
        }
        return segments.skipTarget(currentPositionMs)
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

        private const val MS_PER_SECOND_LONG = 1000L
        internal const val MIN_SCHEDULE_DELAY_MS = 16L
        private const val MIN_POSITION_UPDATE_DELAY_MS = 100L
        internal const val DEFAULT_PLAYBACK_SPEED = 1.0f
    }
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
