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
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.ComposeView
import androidx.core.view.WindowInsetsCompat
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.lifecycleScope
import androidx.media3.common.C
import androidx.media3.common.Player
import androidx.media3.common.text.Cue
import androidx.media3.session.MediaController
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.CaptionStyleCompat
import androidx.media3.ui.PlayerView
import androidx.media3.ui.SubtitleView
import com.github.libretube.R
import com.github.libretube.api.obj.ChapterSegment
import com.github.libretube.api.obj.Segment
import com.github.libretube.constants.PreferenceKeys
import com.github.libretube.enums.PlayerCommand
import com.github.libretube.extensions.legacyBundleOf
import com.github.libretube.extensions.navigateVideo
import com.github.libretube.extensions.seekBy
import com.github.libretube.extensions.togglePlayPauseState
import com.github.libretube.extensions.updateIfChanged
import com.github.libretube.helpers.AudioHelper
import com.github.libretube.helpers.BrightnessHelper
import com.github.libretube.helpers.HandlerDelayedTaskScheduler
import com.github.libretube.helpers.PlaybackTimelineScheduler
import com.github.libretube.helpers.PlayerHelper
import com.github.libretube.helpers.PlayerTrackUtils
import com.github.libretube.helpers.PreferenceHelper
import com.github.libretube.helpers.ScreenPinHelper
import com.github.libretube.helpers.WindowHelper
import com.github.libretube.player.PlaybackSession
import com.github.libretube.services.AbstractPlayerService
import com.github.libretube.shared.ui.audio.PlayAction
import com.github.libretube.shared.ui.audio.VolumeSwipe
import com.github.libretube.shared.ui.controls.Brightness
import com.github.libretube.shared.ui.controls.BrightnessSwipe
import com.github.libretube.shared.ui.controls.ControlsListener
import com.github.libretube.shared.ui.controls.GestureFeedback
import com.github.libretube.shared.ui.controls.ScreenPinState
import com.github.libretube.shared.ui.controls.VideoAction
import com.github.libretube.shared.ui.controls.VideoControls
import com.github.libretube.shared.ui.controls.VideoControlsController
import com.github.libretube.shared.ui.controls.VideoControlsHost
import com.github.libretube.shared.ui.controls.VideoControlsUi
import com.github.libretube.shared.ui.player.PlayerSheet
import com.github.libretube.ui.base.BaseActivity
import com.github.libretube.ui.compose.AppTheme
import com.github.libretube.ui.controllers.AppVideoOptions
import com.github.libretube.ui.controllers.FullscreenGestureAnimationController
import com.github.libretube.ui.controllers.LongPressSpeed
import com.github.libretube.ui.controllers.PlayerResolutionController
import com.github.libretube.ui.extensions.requestScreenPin
import com.github.libretube.ui.extensions.toggleSystemBars
import com.github.libretube.ui.interfaces.CustomPlayerCallback
import com.github.libretube.ui.interfaces.PlayerGestureOptions
import com.github.libretube.ui.interfaces.TimeFrameReceiver
import com.github.libretube.ui.listeners.PlayerGestureController
import com.github.libretube.ui.models.ChaptersViewModel
import com.github.libretube.ui.models.CommonPlayerViewModel
import com.github.libretube.ui.models.PlayerViewModel
import com.github.libretube.ui.sheets.ChaptersBottomSheet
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
) : PlayerView(context, attributeSet), PlayerGestureOptions {
    private val scope = MainScope()

    val controls =
        VideoControlsController(scope, ControlsListener(::onShownChanged, ::onLockedChanged))

    /** What the parent fragment does when one of its buttons is clicked. */
    var onAction: (VideoAction) -> Unit = {}

    /** Where the previews of the time bar come from. */
    var frames: TimeFrameReceiver? = null

    private val audioHelper = AudioHelper(context)
    private val brightnessHelper by lazy { BrightnessHelper(activity) }
    private val brightness =
        object : Brightness {
            override var value
                get() = brightnessHelper.savedWindowBrightness
                set(value) {
                    brightnessHelper.windowBrightness = value
                }

            override fun reset() = brightnessHelper.resetToSystemBrightness()
        }
    private val gestures =
        GestureFeedback(
            scope,
            VolumeSwipe(
                { true },
                { audioHelper.deviceVolume },
                { audioHelper.deviceVolume = it },
                ::pixelsPerPercent,
            ),
            BrightnessSwipe(brightness, ::pixelsPerPercent),
        )

    private var playerGestureController: PlayerGestureController
    private val resolutions = PlayerResolutionController(this) { playerCallback.isVideoShort() }
    private val videoOptions =
        AppVideoOptions(
            playerView = this,
            resolutions = resolutions,
            onCaptionSelected = { playerViewModel?.currentCaptionId = it },
            getVideoId = { playerCallback.getVideoId() },
        )
    private val longPressSpeed =
        LongPressSpeed(PlaybackSession.instance, PlayerHelper.MAXIMUM_PLAYBACK_SPEED)
    private lateinit var chaptersViewModel: ChaptersViewModel
    private var fullscreenGestureAnimationController: FullscreenGestureAnimationController
    private var sheets: PlayerSheetPresenter? = null
    private var chaptersSheet: ChaptersBottomSheet? = null

    /** Objects from the parent fragment */
    private val runnableHandler = Handler(Looper.getMainLooper())
    private val timelineScheduler =
        PlaybackTimelineScheduler(HandlerDelayedTaskScheduler(runnableHandler))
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
        playerGestureController = PlayerGestureController(activity, this)
        fullscreenGestureAnimationController =
            FullscreenGestureAnimationController(
                playerView = this,
                videoFrameView = findViewById(androidx.media3.ui.R.id.exo_content_frame),
                onSwipeUpCompleted = {
                    if (!isFullscreen()) playerCallback.toggleFullscreen()
                },
                onSwipeDownCompleted = {
                    if (isFullscreen()) playerCallback.toggleFullscreen()
                },
            )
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
        this.chaptersViewModel = chaptersViewModel
        this.playerViewModel = playerViewModel
        this.commonPlayerViewModel = commonPlayerViewModel
        this.viewLifecycleOwner = viewLifecycleOwner
        this.playerCallback = playerCallback
        playerViewListener?.let { super.player?.removeListener(it) }
        super.player = player

        applyCaptionsStyle()
        resizeMode = resizeModePref

        controls.update {
            copy(
                playsNext = PlayerHelper.autoPlayEnabled,
                seekSeconds = seekSeconds().takeIf { !PlayerHelper.doubleTapToSeek },
            )
        }

        // restore the duration type from the previous session
        updateDisplayedDurationType()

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

        updateCurrentPosition()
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
        if (player != null && ::chaptersViewModel.isInitialized) {
            syncQueueButtons()
            setCurrentChapterName()
            updateCurrentPosition()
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

    /** Update the displayed duration of the video */
    private fun updateDisplayedDuration() {
        if (playerCallback.isVideoLive()) return

        val duration = player?.duration?.div(1000) ?: return
        if (duration < 0) return

        val durationWithoutSegments =
            duration -
                playerViewModel
                    ?.segments
                    ?.value
                    .orEmpty()
                    .sumOf {
                        val (start, end) = it.segmentStartAndEnd
                        end.toDouble() - start.toDouble()
                    }
                    .toLong()
        controls.update {
            val shortened = (durationWithoutSegments * 1000).takeIf { it < duration * 1000 }
            copy(shortenedMillis = shortened, durationMillis = duration * 1000)
        }
    }

    fun resetSponsorBlockSkip() = setSponsorBlockSkip(true)

    private fun setSponsorBlockSkip(enabled: Boolean) {
        sponsorBlockSkipEnabled = enabled
        controls.update { copy(sponsorBlock = sponsorBlock?.let { enabled }) }
        onSponsorBlockSkipChanged()
    }

    /** Shows the current chapter, and the next one once it begins. */
    fun setCurrentChapterName() {
        val player =
            player
                ?: run {
                    timelineScheduler.cancel(PlaybackTimelineScheduler.CHAPTER_TOKEN)
                    return
                }
        if (!::chaptersViewModel.isInitialized) return
        val chapters = chaptersViewModel.chapters

        // the following logic to set the chapter title can be skipped if no chapters are available
        if (chapters.isEmpty()) {
            controls.update { copy(chapter = null) }
            timelineScheduler.cancel(PlaybackTimelineScheduler.CHAPTER_TOKEN)
            return
        }

        val currentIndex =
            timelineScheduler.evaluateAndScheduleChapters(
                currentPositionMs = player.currentPosition,
                playbackSpeed = player.playbackParameters.speed,
                isPlaying = player.isPlaying,
                isViewAttached = isAttachedToWindow,
                chapters = chapters,
                onReschedule = { setCurrentChapterName() },
            )

        val newChapterName = currentIndex?.let { chapters[it].title.trim() }.orEmpty()

        chaptersViewModel.currentChapterIndex.updateIfChanged(currentIndex ?: -1)

        controls.update { copy(chapter = newChapterName) }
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

    private fun updateDisplayedDurationType(showTimeLeft: Boolean? = null) {
        var shouldShowTimeLeft =
            showTimeLeft ?: PreferenceHelper.getBoolean(PreferenceKeys.SHOW_TIME_LEFT, false)
        // always show the time left only if it's a livestream
        if (playerCallback.isVideoLive()) shouldShowTimeLeft = true
        if (showTimeLeft != null) {
            // save whether to show time left or duration for next session
            PreferenceHelper.putBoolean(PreferenceKeys.SHOW_TIME_LEFT, shouldShowTimeLeft)
        }
        controls.update { copy(showsTimeLeft = shouldShowTimeLeft) }
    }

    private fun onShownChanged(isShown: Boolean) {
        if (isShown) {
            updateScreenPinButton()
            updateCurrentPosition()
        } else {
            timelineScheduler.cancel(PlaybackTimelineScheduler.POSITION_TOKEN)
        }
        if (isFullscreen()) toggleSystemBars(isShown && !controls.isLocked)
    }

    private fun onLockedChanged(isLocked: Boolean) {
        // disable tap and swipe gesture if the player is locked
        playerGestureController.areControlsLocked = isLocked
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

    private fun seekSeconds() = PlayerHelper.seekIncrement / DateUtils.SECOND_IN_MILLIS

    // the whole range takes most of the height
    private fun pixelsPerPercent() = (height * SWIPE_HEIGHT / PERCENT).coerceAtLeast(1f)

    private fun createControls(): ComposeView {
        val ui = VideoControlsUi(controls, gestures, controlsHost, ::seekSeconds)
        return ComposeView(context).apply {
            // keys are for the player
            descendantFocusability = FOCUS_BLOCK_DESCENDANTS
            setContent { AppTheme(context) { VideoControls(ui) } }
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
                        VideoAction.REWIND -> player?.seekBy(-PlayerHelper.seekIncrement)
                        VideoAction.FORWARD -> player?.seekBy(PlayerHelper.seekIncrement)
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
                        VideoAction.CHAPTERS -> toggleChapters()
                        VideoAction.TIME_LEFT ->
                            updateDisplayedDurationType(!controls.state.showsTimeLeft)
                        VideoAction.LIVE_EDGE -> player?.let { it.seekTo(it.duration) }
                        VideoAction.CLOSE,
                        VideoAction.PREVIOUS,
                        VideoAction.NEXT,
                        VideoAction.SKIP_SEGMENT -> onAction(action)
                    }
                }
            }

    private fun updatePlayAction(player: Player) {
        val action =
            when {
                player.isPlaying -> PlayAction.PAUSE
                player.playbackState == Player.STATE_ENDED -> PlayAction.RESTART
                else -> PlayAction.PLAY
            }
        controls.update { copy(playAction = action) }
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

    private fun toggleChapters() {
        val sheet = chaptersSheet
        if (sheet != null && sheet.isAdded) {
            chaptersSheet = null
            sheet.dismiss()
            return
        }
        val player = player ?: return
        val fragments = supportFragmentManager
        chaptersSheet =
            ChaptersBottomSheet().apply {
                videoSeconds = player.duration / DateUtils.SECOND_IN_MILLIS
                seekTo = player::seekTo
                show(fragments)
            }
    }

    private fun rewind() {
        player?.seekBy(-PlayerHelper.seekIncrement)
        gestures.showSeek(forward = false)
    }

    private fun forward() {
        player?.seekBy(PlayerHelper.seekIncrement)
        gestures.showSeek(forward = true)
    }

    override fun setResizeMode(resizeMode: Int) {
        super.setResizeMode(resizeMode)
        // automatically remember the resize mode for the next session
        resizeModePref = resizeMode
    }

    fun updateCurrentSubtitle(trackId: String?) {
        val player = player as? MediaController ?: return

        player.sendCustomCommand(
            AbstractPlayerService.runPlayerActionCommand,
            legacyBundleOf(
                PlayerCommand.SET_CAPTION_TRACK.name to trackId,
            ),
        )
    }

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

    /** Load the captions style according to the users preferences */
    private fun applyCaptionsStyle() {
        val captionStyle = PlayerHelper.getCaptionStyle(context)
        subtitleView?.apply {
            setApplyEmbeddedFontSizes(false)
            setFixedTextSize(Cue.TEXT_SIZE_TYPE_ABSOLUTE, PlayerHelper.captionsTextSize)
            if (PlayerHelper.useRichCaptionRendering) setViewType(SubtitleView.VIEW_TYPE_WEB)
            if (!PlayerHelper.useSystemCaptionStyle) return
            setApplyEmbeddedStyles(captionStyle == CaptionStyleCompat.DEFAULT)
            setStyle(captionStyle)
        }
    }

    /**
     * Set the current position text (e.g. "10:00 - 17:37"). This does not set the timebar progress,
     * ExoPlayer handles that automatically.
     */
    @SuppressLint("SetTextI18n")
    private fun updateCurrentPosition() {
        val currentPlayer =
            player
                ?: run {
                    timelineScheduler.cancel(PlaybackTimelineScheduler.POSITION_TOKEN)
                    return
                }
        if (!::playerCallback.isInitialized) return

        val currentPositionMs = currentPlayer.currentPosition.takeIf { it != C.TIME_UNSET } ?: 0L
        val duration = currentPlayer.duration.takeIf { it != C.TIME_UNSET } ?: 0
        controls.update {
            copy(
                positionMillis = currentPositionMs,
                durationMillis = duration,
                isLive = playerCallback.isVideoLive(),
            )
        }

        timelineScheduler.evaluateAndSchedulePosition(
            currentPositionMs = currentPositionMs,
            playbackSpeed = currentPlayer.playbackParameters.speed,
            isPlaying = currentPlayer.isPlaying,
            isViewActive = isAttachedToWindow && controls.isShown,
            onReschedule = this::updateCurrentPosition,
        )
    }

    override fun onSingleTap(areControlsLocked: Boolean) {
        controls.toggle()
    }

    override fun onDoubleTapCenterScreen() {
        player?.togglePlayPauseState()
    }

    override fun onDoubleTapLeftScreen() {
        if (!PlayerHelper.doubleTapToSeek) return
        rewind()
    }

    override fun onDoubleTapRightScreen() {
        if (!PlayerHelper.doubleTapToSeek) return
        forward()
    }

    override fun onSwipeLeftScreen(distanceY: Float, positionY: Float) {
        if (!PlayerHelper.swipeGestureEnabled) {
            if (PlayerHelper.fullscreenGesturesEnabled) onSwipeCenterScreen(distanceY, positionY)
            return
        }

        if (controls.isShown) controls.hide()
        gestures.brightness.swipe(distanceY)
    }

    override fun onSwipeRightScreen(distanceY: Float, positionY: Float) {
        if (!PlayerHelper.swipeGestureEnabled) {
            if (PlayerHelper.fullscreenGesturesEnabled) onSwipeCenterScreen(distanceY, positionY)
            return
        }

        if (controls.isShown) controls.hide()
        gestures.volume.swipe(distanceY)
    }

    override fun onSwipeCenterScreen(distanceY: Float, positionY: Float) {
        if (!PlayerHelper.fullscreenGesturesEnabled) return
        fullscreenGestureAnimationController.onSwipe(distanceY, positionY)
    }

    override fun onSwipeEnd() {
        fullscreenGestureAnimationController.onSwipeEnd()
        gestures.endSwipe()
    }

    override fun onZoom() {
        if (!PlayerHelper.pinchGestureEnabled) return
        resizeMode = AspectRatioFrameLayout.RESIZE_MODE_ZOOM

        if (resources.configuration.orientation == Configuration.ORIENTATION_LANDSCAPE) {
            subtitleView?.setBottomPaddingFraction(SUBTITLE_BOTTOM_PADDING_FRACTION)
        }
    }

    override fun onMinimize() {
        if (!PlayerHelper.pinchGestureEnabled) return
        resizeMode = AspectRatioFrameLayout.RESIZE_MODE_FIT

        subtitleView?.setBottomPaddingFraction(SubtitleView.DEFAULT_BOTTOM_PADDING_FRACTION)
    }

    override fun onLongPress() {
        if (!PlayerHelper.longPressFastForward) return

        controls.update { copy(isFastForward = true) }
        val player = player ?: return

        longPressSpeed.begin(player)
    }

    override fun onLongPressEnd() {
        if (!PlayerHelper.longPressFastForward) return

        controls.update { copy(isFastForward = false) }

        player?.let(longPressSpeed::end)
    }

    override fun onFullscreenChange(isFullscreen: Boolean) {
        if (isFullscreen) {
            if (PlayerHelper.swipeGestureEnabled) {
                brightnessHelper.restoreSavedBrightness()
            }
            subtitleView?.setFixedTextSize(
                Cue.TEXT_SIZE_TYPE_ABSOLUTE,
                PlayerHelper.captionsTextSize * 1.5f,
            )
            if (resizeMode == AspectRatioFrameLayout.RESIZE_MODE_ZOOM) {
                subtitleView?.setBottomPaddingFraction(SUBTITLE_BOTTOM_PADDING_FRACTION)
            }
        } else {
            if (PlayerHelper.swipeGestureEnabled) {
                brightnessHelper.resetToSystemBrightness()
            }
            subtitleView?.setFixedTextSize(
                Cue.TEXT_SIZE_TYPE_ABSOLUTE,
                PlayerHelper.captionsTextSize,
            )
            subtitleView?.setBottomPaddingFraction(SubtitleView.DEFAULT_BOTTOM_PADDING_FRACTION)
        }

        updateMarginsByFullscreenMode()
    }

    /** Listen for all child touch events */
    override fun onInterceptTouchEvent(ev: MotionEvent?): Boolean {
        // when a control is clicked, restart the countdown to hide the controller
        controls.onTouched()
        return super.onInterceptTouchEvent(ev)
    }

    override fun onTouchEvent(event: MotionEvent?): Boolean {
        if (event == null) return false
        if (!controls.isEnabled) return false

        return playerGestureController.onTouchEvent(event)
    }

    override fun onKeyUp(keyCode: Int, event: KeyEvent?): Boolean {
        when (keyCode) {
            KeyEvent.KEYCODE_SPACE,
            KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE -> {
                player?.togglePlayPauseState()
            }

            KeyEvent.KEYCODE_DPAD_RIGHT,
            KeyEvent.KEYCODE_MEDIA_FAST_FORWARD -> {
                forward()
            }

            KeyEvent.KEYCODE_DPAD_LEFT,
            KeyEvent.KEYCODE_MEDIA_REWIND -> {
                rewind()
            }

            KeyEvent.KEYCODE_N,
            KeyEvent.KEYCODE_NAVIGATE_NEXT -> {
                PlayingQueue.getNext()?.let { (player as? MediaController)?.navigateVideo(it) }
            }

            KeyEvent.KEYCODE_P,
            KeyEvent.KEYCODE_NAVIGATE_PREVIOUS -> {
                PlayingQueue.getPrev()?.let { (player as? MediaController)?.navigateVideo(it) }
            }

            KeyEvent.KEYCODE_F -> {
                playerCallback.toggleFullscreen()
            }

            else -> return false
        }

        return true
    }

    override fun getViewMeasures(): Pair<Int, Int> {
        return width to height
    }

    var alreadySetDefaultSubtitle: Boolean = false

    fun onPlaybackEvents(player: Player, events: Player.Events) {
        if (
            events.containsAny(
                Player.EVENT_PLAYBACK_STATE_CHANGED,
                Player.EVENT_IS_PLAYING_CHANGED,
                Player.EVENT_PLAY_WHEN_READY_CHANGED,
            )
        ) {
            updatePlayAction(player)

            // keep screen on if the video is playing
            keepScreenOn = player.isPlaying == true
        }

        if (events.contains(Player.EVENT_RENDERED_FIRST_FRAME)) {
            // if the video is not starting automatically, show the controller
            if (!PlayerHelper.playAutomatically) controls.showPermanently()
        }

        if (events.contains(Player.EVENT_RENDERED_FIRST_FRAME) && !alreadySetDefaultSubtitle) {
            // only set the default subtitle at the start of the playback session
            alreadySetDefaultSubtitle = true

            // set default caption language from preferences if caption language is available
            val captions = PlayerTrackUtils.getCaptionTracks(player)
            val defaultLangCaption = captions.firstOrNull {
                it.language == PlayerHelper.defaultSubtitleCode
            }

            updateCurrentSubtitle(defaultLangCaption?.id)

            // if the video is live, the remaining time is displayed instead of duration
            updateDisplayedDurationType()
        }
        if (events.contains(Player.EVENT_MEDIA_METADATA_CHANGED)) {
            // new video started
            alreadySetDefaultSubtitle = false
        }

        if (
            events.containsAny(
                Player.EVENT_IS_PLAYING_CHANGED,
                Player.EVENT_POSITION_DISCONTINUITY,
                Player.EVENT_PLAYBACK_PARAMETERS_CHANGED,
                Player.EVENT_TIMELINE_CHANGED,
            )
        ) {
            setCurrentChapterName()
            updateCurrentPosition()
        }

        updateDisplayedDuration()
    }

    fun getWindow(): Window = currentWindow ?: activity.window

    companion object {
        private const val SWIPE_HEIGHT = 0.7f
        private const val PERCENT = 100
        private const val MILLIS = DateUtils.SECOND_IN_MILLIS
        private const val SUBTITLE_BOTTOM_PADDING_FRACTION = 0.158f
    }
}
