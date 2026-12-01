package com.github.libretube.ui.audio

import android.content.Context
import android.net.Uri
import android.os.Handler
import android.os.Looper
import androidx.compose.ui.graphics.asImageBitmap
import androidx.media3.common.MediaMetadata
import androidx.media3.common.PlaybackParameters
import androidx.media3.common.Player
import androidx.media3.common.Timeline
import com.github.libretube.api.JsonHelper
import com.github.libretube.api.obj.ChapterSegment
import com.github.libretube.constants.IntentData
import com.github.libretube.extensions.updateIfChanged
import com.github.libretube.helpers.HandlerDelayedTaskScheduler
import com.github.libretube.helpers.ImageHelper
import com.github.libretube.helpers.PlaybackTimelineScheduler
import com.github.libretube.shared.ui.audio.AudioPlayerController
import com.github.libretube.shared.ui.audio.PlayAction
import com.github.libretube.ui.models.ChaptersViewModel
import com.github.libretube.util.DataSaverMode
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

/** Keeps what the audio player shows the same as what [player] does. */
internal class AudioFollower(
    private val context: Context,
    private val player: Player,
    private val audio: AudioPlayerController,
    private val chapters: ChaptersViewModel,
    private val scope: CoroutineScope,
) {
    private val timeline =
        PlaybackTimelineScheduler(HandlerDelayedTaskScheduler(Handler(Looper.getMainLooper())))
    private var artworkJob: Job? = null

    var isOffline = false

    /** Whether anything of it can be seen. */
    var isActive = false
        set(value) {
            field = value
            if (value) updateTimes() else timeline.cancelAll()
        }

    private val listener =
        object : Player.Listener {
            override fun onIsPlayingChanged(isPlaying: Boolean) = updateAll()

            override fun onPositionDiscontinuity(
                oldPosition: Player.PositionInfo,
                newPosition: Player.PositionInfo,
                reason: Int,
            ) = updateTimes()

            override fun onPlaybackParametersChanged(playbackParameters: PlaybackParameters) =
                updateTimes()

            override fun onTimelineChanged(timeline: Timeline, reason: Int) = updateTimes()

            override fun onPlaybackStateChanged(playbackState: Int) = updateAll()

            override fun onMediaMetadataChanged(mediaMetadata: MediaMetadata) =
                update(mediaMetadata)
        }

    fun start() {
        player.addListener(listener)
        update(player.mediaMetadata)
        updateAll()
    }

    fun stop() {
        player.removeListener(listener)
        timeline.cancelAll()
        artworkJob?.cancel()
    }

    private fun update(metadata: MediaMetadata) {
        audio.update {
            copy(
                title = metadata.title?.toString().orEmpty(),
                uploader = metadata.artist?.toString().orEmpty(),
            )
        }
        metadata.artworkUri?.let(::loadArtwork)
        // JSON-encode as work-around for https://github.com/androidx/media/issues/564
        val segments: List<ChapterSegment>? =
            metadata.extras?.getString(IntentData.chapters)?.let {
                JsonHelper.json.decodeFromString(it)
            }
        chapters.chaptersLiveData.value = segments.orEmpty()
        audio.update { copy(hasChapters = !segments.isNullOrEmpty()) }
        updateTimes()
    }

    private fun loadArtwork(uri: Uri) {
        artworkJob?.cancel()
        val isLoaded = isOffline || !DataSaverMode.isEnabled(context)
        audio.update { copy(artwork = null, isLoadingArtwork = isLoaded) }
        if (!isLoaded) return
        artworkJob = scope.launch {
            val bitmap = ImageHelper.getImage(context, uri)
            audio.update { copy(artwork = bitmap?.asImageBitmap(), isLoadingArtwork = false) }
        }
    }

    private fun updateAll() {
        val action =
            when {
                player.isPlaying -> PlayAction.PAUSE
                player.playbackState == Player.STATE_ENDED -> PlayAction.RESTART
                else -> PlayAction.PLAY
            }
        audio.update { copy(playAction = action) }
        updateTimes()
    }

    private fun updateTimes() {
        updatePosition()
        updateChapter()
    }

    private fun updatePosition() {
        val duration = player.duration.coerceAtLeast(0)
        val position = if (duration > 0) player.currentPosition.coerceAtLeast(0) else 0
        audio.update { copy(positionMillis = position, durationMillis = duration) }
        timeline.evaluateAndSchedulePosition(
            currentPositionMs = position,
            playbackSpeed = player.playbackParameters.speed,
            isPlaying = player.isPlaying && duration > 0,
            isViewActive = isActive,
            onReschedule = ::updatePosition,
        )
    }

    private fun updateChapter() {
        val index =
            timeline.evaluateAndScheduleChapters(
                currentPositionMs = player.currentPosition,
                playbackSpeed = player.playbackParameters.speed,
                isPlaying = player.isPlaying,
                isViewAttached = isActive,
                chapters = chapters.chapters,
                onReschedule = ::updateChapter,
            )
        index?.let(chapters.currentChapterIndex::updateIfChanged)
    }
}
