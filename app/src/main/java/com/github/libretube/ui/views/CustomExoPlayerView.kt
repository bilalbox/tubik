package com.github.libretube.ui.views

import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.ActivityInfo
import android.content.res.Configuration
import android.os.Handler
import android.os.Looper
import android.text.format.DateUtils
import android.util.AttributeSet
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.Window
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.ComposeView
import androidx.core.view.WindowInsetsCompat
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.lifecycleScope
import androidx.media3.common.Player
import androidx.media3.session.MediaController
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.PlayerView
import com.github.libretube.api.obj.ChapterSegment
import com.github.libretube.api.obj.Segment
import com.github.libretube.constants.PreferenceKeys
import com.github.libretube.domain.settings.AppSettings
import com.github.libretube.extensions.dpToPx
import com.github.libretube.extensions.seekBy
import com.github.libretube.extensions.togglePlayPauseState
import com.github.libretube.helpers.HandlerDelayedTaskScheduler
import com.github.libretube.helpers.PlaybackTimelineScheduler
import com.github.libretube.helpers.PlayerHelper
import com.github.libretube.helpers.PreferenceHelper
import com.github.libretube.helpers.ScreenPinHelper
import com.github.libretube.helpers.WindowHelper
import com.github.libretube.helpers.seekStepMillis
import com.github.libretube.helpers.value
import com.github.libretube.player.PlaybackSession
import com.github.libretube.shared.ui.controls.ControlsListener
import com.github.libretube.shared.ui.controls.ScreenPinState
import com.github.libretube.shared.ui.controls.VideoAction
import com.github.libretube.shared.ui.controls.VideoControls
import com.github.libretube.shared.ui.controls.VideoControlsController
import com.github.libretube.shared.ui.controls.VideoControlsHost
import com.github.libretube.shared.ui.controls.VideoControlsUi
import com.github.libretube.shared.ui.controls.VideoGestures
import com.github.libretube.shared.ui.player.PlayerSheet
import com.github.libretube.ui.base.BaseActivity
import com.github.libretube.ui.compose.AppTheme
import com.github.libretube.ui.controllers.AppVideoOptions
import com.github.libretube.ui.controllers.LongPressSpeed
import com.github.libretube.ui.controllers.PlayerResolutionController
import com.github.libretube.ui.extensions.requestScreenPin
import com.github.libretube.ui.extensions.toggleSystemBars
import com.github.libretube.ui.interfaces.CustomPlayerCallback
import com.github.libretube.ui.interfaces.TimeFrameReceiver
import com.github.libretube.ui.models.ChaptersViewModel
import com.github.libretube.ui.models.CommonPlayerViewModel
import com.github.libretube.ui.models.PlayerViewModel
import com.github.libretube.ui.sheets.PlayerSheetPresenter
import com.github.libretube.util.AccessControl
import com.github.libretube.util.PlayingQueue
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.cancelChildren
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@SuppressLint("ClickableViewAccessibility")
@androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
class CustomExoPlayerView(
    context: Context,
    attributeSet: AttributeSet? = null,
) : PlayerView(context, attributeSet) {
    private val scope = MainScope()

    val controls =
        VideoControlsController(scope, ControlsListener(::onShownChanged, ::onLockedChanged))

    /** What the parent fragment does when one of its buttons is clicked. */
    var onAction: (VideoAction) -> Unit = {}

    /** Where the previews of the time bar come from. */
    var frames: TimeFrameReceiver? = null

    private val levels = PlayerLevels(scope, this) { activity }

    private val resolutions = PlayerResolutionController(this) { playerCallback.isVideoShort() }
    private val videoOptions =
        AppVideoOptions(
            playerView = this,
            resolutions = resolutions,
            onCaptionSelected = { playerViewModel?.currentCaptionId = it },
            getVideoId = { playerCallback.getVideoId() },
            getVideoTitle = { playerCallback.getVideoTitle() },
            getSubtitles = { playerCallback.getSubtitles() },
        )
    private val longPressSpeed =
        LongPressSpeed(PlaybackSession.instance, PlayerHelper.MAXIMUM_PLAYBACK_SPEED)
    private var sheets: PlayerSheetPresenter? = null

    /** Objects from the parent fragment */
    private val runnableHandler = Handler(Looper.getMainLooper())
    private val timelineScheduler =
        PlaybackTimelineScheduler(HandlerDelayedTaskScheduler(runnableHandler))
    internal val timeline = PlayerTimeline(this, controls, timelineScheduler)
    internal val captions = PlayerCaptions(this)
    private var playerViewListener: Player.Listener? = null
    private val queueChangedListener: () -> Unit = {
        runnableHandler.post { syncQueueButtons() }
    }

    private var resizeModePref: Int
        set(value) {
            PreferenceHelper.putInt(
                PreferenceKeys.PLAYER_RESIZE_MODE,
                value,
            )
        }
        get() =
            PreferenceHelper.getInt(
                PreferenceKeys.PLAYER_RESIZE_MODE,
                AspectRatioFrameLayout.RESIZE_MODE_FIT,
            )

    private val activity
        get() = context as BaseActivity

    private val supportFragmentManager
        get() = activity.supportFragmentManager

    private var playerViewModel: PlayerViewModel? = null
    private var commonPlayerViewModel: CommonPlayerViewModel? = null
    private var viewLifecycleOwner: LifecycleOwner? = null

    /**
     * The window that needs to be addressed for showing and hiding the system bars If null, the
     * activity's default/main window will be used
     */
    var currentWindow: Window? = null

    /** Whether the Skip button is offered for the current video; reset for each new video. */
    var sponsorBlockSkipEnabled = true
        private set

    var onSponsorBlockSkipChanged: () -> Unit = {}

    private lateinit var playerCallback: CustomPlayerCallback

    init {
        // what Media3 would show is replaced
        useController = false
        controls.enable(true)
        addView(createControls())
    }

    fun initialize(
        chaptersViewModel: ChaptersViewModel,
        commonPlayerViewModel: CommonPlayerViewModel,
        playerViewModel: PlayerViewModel,
        viewLifecycleOwner: LifecycleOwner,
        playerCallback: CustomPlayerCallback,
        player: Player,
    ) {
        this.playerViewModel = playerViewModel
        this.commonPlayerViewModel = commonPlayerViewModel
        this.viewLifecycleOwner = viewLifecycleOwner
        this.playerCallback = playerCallback
        timeline.chapters = chaptersViewModel
        timeline.isLive = playerCallback::isVideoLive
        timeline.segments = { playerViewModel.segments.value.orEmpty() }
        playerViewListener?.let { super.player?.removeListener(it) }
        super.player = player

        captions.applyStyle()
        resizeMode = resizeModePref

        controls.update {
            copy(
                playsNext = PlayerHelper.autoPlayEnabled,
                seekSeconds = seekSeconds().takeIf { !AppSettings.DoubleTapSeek.value },
            )
        }

        // restore the duration type from the previous session
        timeline.setDurationType()

        sheets?.close()
        sheets =
            (player as? MediaController)?.let {
                PlayerSheetPresenter(activity, viewLifecycleOwner, it, videoOptions)
            }

        updateScreenPinButton()

        viewLifecycleOwner.lifecycleScope.launch {
            PlaybackSession.instance.state.collect { sessionState ->
                controls.update { copy(isMuted = sessionState.isOverloadMuted) }
            }
        }

        updateMarginsByFullscreenMode()

        commonPlayerViewModel.isFullscreen.observe(viewLifecycleOwner) { isFullscreen ->
            controls.update { copy(isFullscreen = isFullscreen) }
            onFullscreenChange(isFullscreen)
            resolutions.update(isFullscreen)
        }

        PlayingQueue.addOnQueueChangedListener(queueChangedListener)
        syncQueueButtons()

        val listener =
            object : Player.Listener {
                override fun onEvents(player: Player, events: Player.Events) {
                    super.onEvents(player, events)
                    this@CustomExoPlayerView.onPlaybackEvents(player, events)
                }

                override fun onIsPlayingChanged(isPlaying: Boolean) {
                    super.onIsPlayingChanged(isPlaying)
                    keepScreenOn = isPlaying
                }
            }
        playerViewListener = listener
        player.addListener(listener)

        updatePlayAction(player)

        if (player.isPlaying) keepScreenOn = true

        timeline.updatePosition()
    }

    /**
     * @see CustomExoPlayerView.initialize
     * @see CustomExoPlayerView.detachPlayer
     */
    @Deprecated(
        "Use `initialize()` instead to attach `Player` and use `detachPlayer()` to detach it",
    )
    override fun setPlayer(player: Player?) {
        super.setPlayer(player)
    }

    private fun teardownPlaybackCallbacks() {
        PlayingQueue.removeOnQueueChangedListener(queueChangedListener)
        timelineScheduler.cancelAll()
        runnableHandler.removeCallbacksAndMessages(null)
    }

    /** The player is gone. Not for changing windows, which full screen does. */
    fun cancelPending() {
        controls.countdown.cancel()
        scope.coroutineContext.cancelChildren()
    }

    fun detachPlayer() {
        cancelPending()
        sheets?.close()
        sheets = null
        playerViewListener?.let { super.player?.removeListener(it) }
        playerViewListener = null
        teardownPlaybackCallbacks()
        super.setPlayer(null)
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        PlayingQueue.addOnQueueChangedListener(queueChangedListener)
        if (player != null && timeline.chapters != null) {
            syncQueueButtons()
            timeline.updateChapter()
            timeline.updatePosition()
        }
    }

    override fun onDetachedFromWindow() {
        teardownPlaybackCallbacks()
        super.onDetachedFromWindow()
    }

    private fun syncQueueButtons() {
        controls.update {
            copy(hasPrevious = PlayingQueue.hasPrev(), hasNext = PlayingQueue.hasNext())
        }
    }

    fun resetSponsorBlockSkip() = setSponsorBlockSkip(true)

    /** Shows the current chapter, and the next one once it begins. */
    fun setCurrentChapterName() = timeline.updateChapter()

    private fun setSponsorBlockSkip(enabled: Boolean) {
        sponsorBlockSkipEnabled = enabled
        controls.update { copy(sponsorBlock = sponsorBlock?.let { enabled }) }
        onSponsorBlockSkipChanged()
    }

    fun toggleSystemBars(showBars: Boolean) {
        getWindow()
            .toggleSystemBars(
                types =
                    if (showBars) {
                        WindowHelper.getGestureControlledBars(context)
                    } else {
                        WindowInsetsCompat.Type.systemBars()
                    },
                showBars = showBars,
            )
    }

    private fun onShownChanged(isShown: Boolean) {
        if (isShown) {
            updateScreenPinButton()
            timeline.updatePosition()
        } else {
            timeline.cancelPosition()
        }
        if (isFullscreen()) toggleSystemBars(isShown && !controls.isLocked)
    }

    private fun onLockedChanged(isLocked: Boolean) {
        if (isFullscreen()) toggleSystemBars(!isLocked)
    }

    private fun updateScreenPinButton() {
        val state =
            when {
                !AccessControl.instance.policy.screenPinEnabled -> ScreenPinState.HIDDEN
                ScreenPinHelper.isPinned(context) -> ScreenPinState.PINNED
                else -> ScreenPinState.UNPINNED
            }
        controls.update { copy(screenPin = state) }
    }

    private fun seekSeconds() = seekStepMillis / DateUtils.SECOND_IN_MILLIS

    private fun createControls(): ComposeView {
        val gestures =
            VideoGestures(
                controls,
                levels.feedback,
                videoGestureSettings(),
                PlayerGestureHost(this, longPressSpeed) { playerCallback.toggleFullscreen() },
            )
        gestures.fullscreen.threshold = SWIPE_DISTANCE
        val ui = VideoControlsUi(controls, levels.feedback, gestures, controlsHost, ::seekSeconds)
        return ComposeView(context).apply {
            // keys are for the player
            descendantFocusability = FOCUS_BLOCK_DESCENDANTS
            setContent {
                val scale = gestures.fullscreen.scale
                LaunchedEffect(scale) { this@CustomExoPlayerView.scaleVideo(scale) }
                AppTheme(context) { VideoControls(ui) }
            }
        }
    }

    private val controlsHost
        get() =
            object : VideoControlsHost {
                override fun seekTo(positionMillis: Long) {
                    player?.seekTo(positionMillis)
                }

                override suspend fun preview(positionMillis: Long) = frames?.let {
                    withContext(Dispatchers.IO) { it.getFrameAtTime(positionMillis) }
                        ?.asImageBitmap()
                }

                override fun run(action: VideoAction) {
                    when (action) {
                        VideoAction.TOGGLE_PLAYING -> player?.togglePlayPauseState()
                        VideoAction.REWIND -> player?.seekBy(-seekStepMillis)
                        VideoAction.FORWARD -> player?.seekBy(seekStepMillis)
                        VideoAction.FULLSCREEN -> playerCallback.toggleFullscreen()
                        VideoAction.AUTOPLAY -> {
                            val playsNext = !PlayerHelper.autoPlayEnabled
                            PlayerHelper.autoPlayEnabled = playsNext
                            controls.update { copy(playsNext = playsNext) }
                        }
                        VideoAction.SPONSOR_BLOCK -> setSponsorBlockSkip(!sponsorBlockSkipEnabled)
                        VideoAction.SCREEN_PIN ->
                            activity.requestScreenPin { updateScreenPinButton() }
                        VideoAction.QUEUE -> sheets?.open(PlayerSheet.QUEUE)
                        VideoAction.OPTIONS -> sheets?.open(PlayerSheet.MENU)
                        VideoAction.TIME_LEFT ->
                            timeline.setDurationType(!controls.state.showsTimeLeft)
                        VideoAction.LIVE_EDGE -> player?.let { it.seekTo(it.duration) }
                        VideoAction.CAPTIONS -> sheets?.open(PlayerSheet.CAPTIONS)
                        VideoAction.SPEED -> sheets?.open(PlayerSheet.PLAYBACK)
                        VideoAction.TOGGLE_MUTE -> Unit
                        VideoAction.CHAPTERS,
                        VideoAction.CLOSE,
                        VideoAction.PREVIOUS,
                        VideoAction.NEXT,
                        VideoAction.SKIP_SEGMENT -> onAction(action)
                    }
                }
            }

    fun setSegments(segments: List<Segment>) {
        val ranges = segments.map {
            val (start, end) = it.segmentStartAndEnd
            (start * MILLIS).toLong()..(end * MILLIS).toLong()
        }
        controls.update {
            copy(
                marks = marks.copy(segments = ranges),
                sponsorBlock = sponsorBlockSkipEnabled.takeIf { segments.isNotEmpty() },
            )
        }
    }

    fun setChapters(chapters: List<ChapterSegment>) = controls.update {
        copy(marks = marks.copy(chapters = chapters.map { it.start * MILLIS }))
    }

    override fun setResizeMode(resizeMode: Int) {
        super.setResizeMode(resizeMode)
        // automatically remember the resize mode for the next session
        resizeModePref = resizeMode
    }

    fun updateCurrentSubtitle(trackId: String?) = captions.select(trackId)

    fun setToDefaultResolution() = resolutions.setToDefault()

    fun isFullscreen() = commonPlayerViewModel?.isFullscreen?.value ?: false

    override fun onConfigurationChanged(newConfig: Configuration?) {
        super.onConfigurationChanged(newConfig)

        updateMarginsByFullscreenMode()
    }

    /** Updates the margins according to the current orientation and fullscreen mode */
    fun updateMarginsByFullscreenMode() {
        // add a margin to the top and the bottom bar in landscape mode for notches
        val isForcedLandscape =
            activity.requestedOrientation == ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
        val isInLandscape =
            resources.configuration.orientation == Configuration.ORIENTATION_LANDSCAPE
        controls.update {
            val isLandscape = isInLandscape || isForcedLandscape
            copy(avoidsCutout = activity.hasCutout && isFullscreen() && isLandscape)
        }
    }

    private fun onFullscreenChange(isFullscreen: Boolean) {
        if (isFullscreen) {
            if (AppSettings.SwipeControls.value) {
                levels.brightness.restoreSavedBrightness()
            }
        } else {
            if (AppSettings.SwipeControls.value) {
                levels.brightness.resetToSystemBrightness()
            }
        }

        captions.onFullscreenChange(isFullscreen)
        updateMarginsByFullscreenMode()
    }

    /** Listen for all child touch events */
    override fun onInterceptTouchEvent(ev: MotionEvent?): Boolean {
        // when a control is clicked, restart the countdown to hide the controller
        controls.onTouched()
        return super.onInterceptTouchEvent(ev)
    }

    // gestures are detected by the controls
    override fun onTouchEvent(event: MotionEvent?): Boolean = false

    override fun onKeyUp(keyCode: Int, event: KeyEvent?): Boolean =
        onPlayerKey(keyCode, player, ::seek) { playerCallback.toggleFullscreen() }

    private fun seek(forward: Boolean) {
        val increment = seekStepMillis
        player?.seekBy(if (forward) increment else -increment)
        levels.feedback.showSeek(forward)
    }

    fun getWindow(): Window = currentWindow ?: activity.window

    companion object {
        private val SWIPE_DISTANCE = 50f.dpToPx().toFloat()
        private const val MILLIS = DateUtils.SECOND_IN_MILLIS
    }
}
