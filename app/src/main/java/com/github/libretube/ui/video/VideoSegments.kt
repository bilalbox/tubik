package com.github.libretube.ui.video

import android.os.Handler
import android.os.Looper
import androidx.core.graphics.drawable.toDrawable
import com.github.libretube.R
import com.github.libretube.api.obj.ChapterSegment
import com.github.libretube.api.obj.Segment
import com.github.libretube.db.DatabaseHolder
import com.github.libretube.domain.SponsorBlock
import com.github.libretube.enums.FileType
import com.github.libretube.extensions.nioPath
import com.github.libretube.helpers.ChapterHighlightDrawables
import com.github.libretube.helpers.HandlerDelayedTaskScheduler
import com.github.libretube.helpers.PlaybackTimelineScheduler
import com.github.libretube.ui.base.BaseActivity
import com.github.libretube.ui.interfaces.TimeFrameReceiver
import com.github.libretube.ui.views.CustomExoPlayerView
import com.github.libretube.util.OfflineTimeFrameReceiver
import com.github.libretube.util.OnlineTimeFrameReceiver
import kotlin.io.path.exists
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** The parts of the video that SponsorBlock knows about, and pictures out of the video. */
internal class VideoSegments(
    private val activity: BaseActivity,
    private val models: VideoModels,
    private val view: CustomExoPlayerView,
    private val scope: CoroutineScope,
    private val canSkip: () -> Boolean,
) {
    private val timeline =
        PlaybackTimelineScheduler(HandlerDelayedTaskScheduler(Handler(Looper.getMainLooper())))
    private var skippable: Segment? = null

    private val session
        get() = models.session

    fun stop() = timeline.cancelAll()

    /** Offers to skip the segment the video is in, now and whenever another one begins. */
    fun check() {
        val player = session.connection?.player
        if (player == null) {
            timeline.cancel(PlaybackTimelineScheduler.SEGMENT_TOKEN)
            return
        }
        val segment =
            timeline.evaluateAndScheduleSegments(
                currentPositionMs = player.currentPosition,
                playbackSpeed = player.playbackParameters.speed,
                isPlaying = player.isPlaying,
                segments = models.player.segments.value.orEmpty(),
                onReschedule = ::check,
            )
        setCanSkip(segment != null && view.sponsorBlockSkipEnabled && canSkip())
        skippable = segment
    }

    fun setCanSkip(canSkip: Boolean) = view.controls.update { copy(canSkipSegment = canSkip) }

    fun skip() {
        val segment = skippable ?: return
        val end = segment.segmentStartAndEnd.second * MILLIS
        session.connection?.player?.seekTo(end.toLong())
        setCanSkip(false)
        check()
    }

    fun loadFrames() {
        view.frames = null
        scope.launch { view.frames = frames() }
    }

    /** It may be known before or after the rest of the video. */
    fun loadHighlight() {
        val highlight =
            models.player.segments.value.orEmpty().firstOrNull {
                it.category == SponsorBlock.HIGHLIGHT_CATEGORY
            } ?: return
        val start = highlight.segmentStartAndEnd.first.toLong()
        scope.launch {
            val frames = frames() ?: return@launch
            val frame = withContext(Dispatchers.IO) { frames.getFrameAtTime(start * MILLIS) }
            val title = activity.getString(R.string.chapters_videoHighlight)
            val chapter = ChapterSegment(title = title, start = start, isHighlight = true)
            ChapterHighlightDrawables[chapter] = frame?.toDrawable(activity.resources)
            val chapters = models.chapters.chapters.filter { it != chapter } + chapter
            models.chapters.chaptersLiveData.value = chapters.sortedBy { it.start }
        }
    }

    private suspend fun frames(): TimeFrameReceiver? =
        withContext(Dispatchers.IO) {
            if (session.isOffline) {
                DatabaseHolder.Database.downloadDao()
                    .getDownloadById(session.videoId)
                    ?.downloadItems
                    ?.firstOrNull { it.nioPath.exists() && it.type == FileType.VIDEO }
                    ?.let { OfflineTimeFrameReceiver(activity, it.nioPath) }
            } else {
                session.streams?.let { OnlineTimeFrameReceiver(activity, it.previewFrames) }
            }
        }

    private companion object {
        const val MILLIS = 1000L
    }
}
