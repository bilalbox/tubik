package com.github.libretube.ui.views

import androidx.media3.common.C
import androidx.media3.ui.PlayerView
import com.github.libretube.api.obj.Segment
import com.github.libretube.constants.PreferenceKeys
import com.github.libretube.extensions.updateIfChanged
import com.github.libretube.helpers.PlaybackTimelineScheduler
import com.github.libretube.helpers.PreferenceHelper
import com.github.libretube.shared.ui.controls.VideoControlsController
import com.github.libretube.ui.models.ChaptersViewModel

private const val Millis = 1000

/** The position, duration and chapter that the controls of [view] show, while it is played. */
@androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
internal class PlayerTimeline(
    private val view: PlayerView,
    private val controls: VideoControlsController,
    private val scheduler: PlaybackTimelineScheduler,
) {
    /** Null until the player is set up. */
    var chapters: ChaptersViewModel? = null

    /** Whether a live stream is played, or null until the player is set up. */
    var isLive: (() -> Boolean)? = null

    /** What SponsorBlock would skip. */
    var segments: () -> List<Segment> = { emptyList() }

    /** The duration, and that without the segments that are skipped. */
    fun updateDuration() {
        val duration = view.player?.duration?.div(Millis)
        // unknown until the player is set up
        if (isLive?.invoke() != false || duration == null || duration < 0) return
        val skipped =
            segments()
                .sumOf {
                    val (start, end) = it.segmentStartAndEnd
                    end.toDouble() - start.toDouble()
                }
                .toLong()
        val withoutSegments = duration - skipped
        controls.update {
            val shortened = (withoutSegments * Millis).takeIf { it < duration * Millis }
            copy(shortenedMillis = shortened, durationMillis = duration * Millis)
        }
    }

    /** @param showTimeLeft the user's choice, which is remembered, or null for the saved one */
    fun setDurationType(showTimeLeft: Boolean? = null) {
        var shows =
            showTimeLeft ?: PreferenceHelper.getBoolean(PreferenceKeys.SHOW_TIME_LEFT, false)
        // a live stream only has the time left
        if (isLive?.invoke() == true) shows = true
        if (showTimeLeft != null) PreferenceHelper.putBoolean(PreferenceKeys.SHOW_TIME_LEFT, shows)
        controls.update { copy(showsTimeLeft = shows) }
    }

    /** Shows the current chapter, and the next one once it begins. */
    fun updateChapter() {
        val player = view.player
        val model = chapters
        if (player == null || model == null) {
            if (player == null) scheduler.cancel(PlaybackTimelineScheduler.CHAPTER_TOKEN)
            return
        }
        val chapters = model.chapters
        if (chapters.isEmpty()) {
            controls.update { copy(chapter = null) }
            scheduler.cancel(PlaybackTimelineScheduler.CHAPTER_TOKEN)
            return
        }
        val current =
            scheduler.evaluateAndScheduleChapters(
                currentPositionMs = player.currentPosition,
                playbackSpeed = player.playbackParameters.speed,
                isPlaying = player.isPlaying,
                isViewAttached = view.isAttachedToWindow,
                chapters = chapters,
                onReschedule = ::updateChapter,
            )
        model.currentChapterIndex.updateIfChanged(current ?: -1)
        controls.update { copy(chapter = current?.let { chapters[it].title.trim() }.orEmpty()) }
    }

    /** The position the time bar shows, which Media3 doesn't keep up to date by itself. */
    fun updatePosition() {
        val player =
            view.player
                ?: run {
                    scheduler.cancel(PlaybackTimelineScheduler.POSITION_TOKEN)
                    return
                }
        val isLive = isLive ?: return
        val position = player.currentPosition.takeIf { it != C.TIME_UNSET } ?: 0L
        val duration = player.duration.takeIf { it != C.TIME_UNSET } ?: 0
        controls.update {
            copy(positionMillis = position, durationMillis = duration, isLive = isLive())
        }
        scheduler.evaluateAndSchedulePosition(
            currentPositionMs = position,
            playbackSpeed = player.playbackParameters.speed,
            isPlaying = player.isPlaying,
            isViewActive = view.isAttachedToWindow && controls.isShown,
            onReschedule = ::updatePosition,
        )
    }

    fun cancelPosition() = scheduler.cancel(PlaybackTimelineScheduler.POSITION_TOKEN)
}
