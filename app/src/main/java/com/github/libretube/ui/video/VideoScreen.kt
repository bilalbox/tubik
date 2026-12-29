package com.github.libretube.ui.video

import android.annotation.SuppressLint
import android.graphics.Color
import android.view.LayoutInflater
import androidx.annotation.OptIn
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.lifecycleScope
import androidx.media3.common.util.UnstableApi
import com.github.libretube.R
import com.github.libretube.api.obj.Segment
import com.github.libretube.api.obj.Streams
import com.github.libretube.compat.PictureInPictureCompat
import com.github.libretube.domain.PlaybackQueue
import com.github.libretube.domain.SkipSegments
import com.github.libretube.domain.settings.AppSettings
import com.github.libretube.helpers.value
import com.github.libretube.shared.ui.app.ShownLifecycle
import com.github.libretube.shared.ui.audio.PlayAction
import com.github.libretube.shared.ui.controls.VideoAction
import com.github.libretube.shared.ui.video.VideoButtons
import com.github.libretube.shared.ui.video.VideoDetails
import com.github.libretube.ui.activities.AbstractPlayerHostActivity
import com.github.libretube.ui.controllers.PlayerVideoPage
import com.github.libretube.ui.interfaces.CustomPlayerCallback
import com.github.libretube.ui.views.CustomExoPlayerView
import kotlinx.coroutines.launch

/** One video player in one activity. The view stays the same, so that its surface does. */
@SuppressLint("InflateParams")
@OptIn(UnstableApi::class)
internal class VideoScreen(
    private val activity: AbstractPlayerHostActivity,
    private val models: VideoModels,
    private val layer: VideoPlayerLayer,
) {
    private val session = models.session

    /** For as long as the player is open here. */
    val owner = ShownLifecycle(activity.lifecycle) { visibility.on(it) }

    val view =
        LayoutInflater.from(activity).inflate(R.layout.video_player, null) as CustomExoPlayerView

    val actions = VideoActionsHost(activity, models, view)

    val segments =
        VideoSegments(activity, models, view, owner.lifecycleScope) {
            // a button already visible in picture-in-picture was hidden by that
            models.common.isMiniPlayerVisible.value != true && !layer.pip.isIn
        }

    val page: PlayerVideoPage = createPage()

    val panels = VideoPanels(activity, models, page)

    val sizes = VideoSizes(activity, models, layer, this)

    private val visibility = VideoVisibility(activity, layer, this)

    var playAction by mutableStateOf(PlayAction.PLAY)
        private set

    private var follower: VideoFollower? = null
    internal var isEnded = false
        private set

    private val queue = PlaybackQueue.instance

    fun start() {
        view.setBackgroundColor(Color.BLACK)
        view.onAction = ::run
        models.chapters.chaptersLiveData.observe(owner) {
            view.setCurrentChapterName()
            view.setChapters(it.orEmpty())
        }
        models.player.segments.observe(owner) {
            page.details.setLabel(it.label)
            view.setSegments(it)
            segments.check()
            segments.loadHighlight()
        }
        models.common.isMiniPlayerVisible.observe(owner) { isMini ->
            view.controls.update { copy(isMini = isMini) }
        }
        showLoading()
        panels.attach()
        owner.follow()
        owner.lifecycleScope.launch { queue.countdown.collect { showCountdown(it != null) } }
    }

    /** There is a connection, which may also have been there before the activity was recreated. */
    fun connect() {
        val player = session.connection?.player ?: return
        follower?.stop()
        follower = VideoFollower(player, session, events).also { it.start() }
        view.initialize(models.chapters, models.common, models.player, owner, callback, player)
        visibility.tell()
        updatePlayAction()
        layer.pip.update()
    }

    /** Goes on with what is played, or plays it again if that isn't known anymore. */
    fun resume() {
        val streams = session.connection?.player?.mediaMetadata?.streams()
        if (streams != null) show(streams) else session.connection?.play(session.videoId)
    }

    fun end() {
        if (isEnded) return
        isEnded = true
        follower?.stop()
        follower = null
        segments.stop()
        view.detachPlayer()
        panels.detach()
        owner.end()
    }

    private fun show(streams: Streams) {
        session.streams = streams
        panels.closeComments()
        setDefaults()
        view.controls.enable(false)
        if (!session.position.isMini && !layer.pip.isIn) view.controls.enable(true)
        page.details.show(VideoDetails(session.videoId, streams, session.isOffline))
        view.controls.update { copy(isLoading = false, title = streams.title) }
        models.chapters.chaptersLiveData.postValue(streams.chapters)
        segments.loadFrames()
        val isFull = !session.position.isMini
        if (isFull && AppSettings.AutoFullscreenShorts.value && streams.isShort) {
            layer.enterFullscreen()
        }
        segments.loadHighlight()
    }

    private fun setDefaults() {
        page.comments.reset()
        segments.check()
        // use the video's default audio track when starting playback
        session.connection?.useMainAudio()
        view.updateCurrentSubtitle(models.player.currentCaptionId)
        view.setToDefaultResolution()
    }

    private fun showLoading() {
        page.details.hide()
        view.controls.update { copy(isLoading = true) }
    }

    private fun updatePlayAction() {
        val player = session.connection?.player ?: return
        playAction =
            when {
                player.isPlaying -> PlayAction.PAUSE
                player.playbackState == androidx.media3.common.Player.STATE_ENDED ->
                    PlayAction.RESTART
                else -> PlayAction.PLAY
            }
    }

    private fun run(action: VideoAction) {
        when (action) {
            VideoAction.CLOSE -> layer.close(stopsService = true)
            VideoAction.PREVIOUS -> queue.previousId?.let { session.connection?.play(it) }
            VideoAction.NEXT -> queue.nextId?.let { session.connection?.play(it) }
            VideoAction.SKIP_SEGMENT -> segments.skip()
            VideoAction.CHAPTERS -> panels.toggleChapters()
            else -> Unit
        }
    }

    private fun showCountdown(isOn: Boolean) {
        if (!isOn) return view.controls.countdown.stop()
        sizes.disableControls()
        view.controls.countdown.start(
            onHidden = { if (!isEnded) sizes.enableControls() },
            onCancel = queue::cancelCountdown,
            onEnd = { session.connection?.playNext() },
        )
    }

    private fun createPage(): PlayerVideoPage {
        val canEnter = layer.pip.isAvailable
        val buttons =
            VideoButtons(
                share = actions::share,
                download = actions::download,
                save = actions::save,
                playAudio = layer::switchToAudio,
                enterPip = if (canEnter) layer.pip::enter else null,
                takeScreenshot = actions::takeScreenshot,
            )
        val player =
            object : PlayerVideoPage.Player {
                override fun openLink(url: String) = actions.openLink(url)

                override fun openComments() = panels.openComments()
            }
        return PlayerVideoPage(activity, owner, player, buttons)
    }

    private val callback =
        object : CustomPlayerCallback {
            override fun toggleFullscreen() {
                view.controls.hide()
                if (layer.isFullscreen) layer.leaveFullscreen() else layer.enterFullscreen()
            }

            override fun getVideoId() = session.videoId

            override fun getVideoTitle() = session.streams?.title.orEmpty()

            override fun getSubtitles() = session.streams?.subtitles.orEmpty()

            override fun isVideoShort() = session.streams?.isShort == true

            override fun isVideoLive() = session.streams?.isLive == true
        }

    private val events =
        object : VideoEvents {
            override val isInPictureInPicture
                get() = PictureInPictureCompat.isInPictureInPictureMode(activity)

            override fun onPlayingChanged() = layer.pip.update()

            override fun onPositionChanged() = segments.check()

            override fun onPlayActionChanged() = updatePlayAction()

            override fun onEnded() {
                segments.setCanSkip(false)
                if (queue.countdown.value == null) view.controls.showPermanently()
            }

            override fun onStoppedInPictureInPicture() = activity.finish()

            override fun onStreams(streams: Streams) {
                show(streams)
            }

            override fun onVideoChanged(videoId: String) {
                if (videoId != session.videoId) view.controls.countdown.stop()
                session.changeVideo(videoId)
                updateSegments { forVideo(videoId) }
            }

            override fun onSegments(segments: List<Segment>) {
                updateSegments { loaded(segments) }
            }

            private fun updateSegments(change: SkipSegments.() -> SkipSegments) {
                val known = models.player.segments
                known.value = known.value?.change()
            }

            override fun onNoVideo() {
                showLoading()
                sizes.disableControls()
                view.controls.update { copy(title = "") }
            }
        }
}
