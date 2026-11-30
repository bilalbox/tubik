package com.github.libretube.ui.views

import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.ActivityInfo
import android.content.res.Configuration
import android.graphics.Color
import android.os.Handler
import android.os.Looper
import android.text.format.DateUtils
import android.util.AttributeSet
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.View
import android.view.Window
import androidx.appcompat.widget.TooltipCompat
import androidx.core.content.ContextCompat
import androidx.core.os.postDelayed
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.isGone
import androidx.core.view.isInvisible
import androidx.core.view.isVisible
import androidx.core.view.marginStart
import androidx.core.view.updateLayoutParams
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.findViewTreeLifecycleOwner
import androidx.lifecycle.lifecycleScope
import androidx.media3.common.C
import androidx.media3.common.PlaybackParameters
import androidx.media3.common.Player
import androidx.media3.common.text.Cue
import androidx.media3.session.MediaController
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.CaptionStyleCompat
import androidx.media3.ui.PlayerView
import androidx.media3.ui.SubtitleView
import androidx.media3.ui.TimeBar
import com.github.libretube.R
import com.github.libretube.constants.IntentData
import com.github.libretube.constants.PreferenceKeys
import com.github.libretube.databinding.CustomExoPlayerViewTemplateBinding
import com.github.libretube.databinding.DoubleTapOverlayBinding
import com.github.libretube.databinding.ExoStyledPlayerControlViewBinding
import com.github.libretube.databinding.PlayerGestureControlsViewBinding
import com.github.libretube.enums.PlayerCommand
import com.github.libretube.extensions.dpToPx
import com.github.libretube.extensions.legacyBundleOf
import com.github.libretube.extensions.navigateVideo
import com.github.libretube.extensions.seekBy
import com.github.libretube.extensions.togglePlayPauseState
import com.github.libretube.extensions.updateIfChanged
import com.github.libretube.helpers.HandlerDelayedTaskScheduler
import com.github.libretube.helpers.PlaybackTimelineScheduler
import com.github.libretube.helpers.PlayerHelper
import com.github.libretube.helpers.PlayerTrackUtils
import com.github.libretube.helpers.PreferenceHelper
import com.github.libretube.helpers.ScreenPinHelper
import com.github.libretube.helpers.WindowHelper
import com.github.libretube.player.PlaybackSession
import com.github.libretube.services.AbstractPlayerService
import com.github.libretube.ui.base.BaseActivity
import com.github.libretube.ui.controllers.FullscreenGestureAnimationController
import com.github.libretube.ui.controllers.PlayerGestureOverlay
import com.github.libretube.ui.controllers.PlayerOptionDialogs
import com.github.libretube.ui.controllers.PlayerResolutionController
import com.github.libretube.ui.extensions.requestScreenPin
import com.github.libretube.ui.extensions.toggleSystemBars
import com.github.libretube.ui.interfaces.CustomPlayerCallback
import com.github.libretube.ui.interfaces.PlayerGestureOptions
import com.github.libretube.ui.interfaces.PlayerOptions
import com.github.libretube.ui.listeners.PlayerGestureController
import com.github.libretube.ui.models.ChaptersViewModel
import com.github.libretube.ui.models.CommonPlayerViewModel
import com.github.libretube.ui.models.PlayerViewModel
import com.github.libretube.ui.sheets.ChaptersBottomSheet
import com.github.libretube.ui.sheets.PlayingQueueSheet
import com.github.libretube.util.AccessControl
import com.github.libretube.util.PlayingQueue
import kotlinx.coroutines.launch

@SuppressLint("ClickableViewAccessibility")
@androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
class CustomExoPlayerView(
    context: Context,
    attributeSet: AttributeSet? = null,
) : PlayerView(context, attributeSet), PlayerOptions, PlayerGestureOptions {
    @Suppress("LeakingThis") val binding = ExoStyledPlayerControlViewBinding.bind(this)
    val backgroundBinding = CustomExoPlayerViewTemplateBinding.bind(this)

    /** Objects for player tap and swipe gesture */
    private val gestureViewBinding: PlayerGestureControlsViewBinding
        get() = backgroundBinding.playerGestureControlsView.binding

    private val doubleTapOverlayBinding: DoubleTapOverlayBinding
        get() = backgroundBinding.doubleTapOverlay.binding

    private var playerGestureController: PlayerGestureController
    private val resolutions = PlayerResolutionController(this) { playerCallback.isVideoShort() }
    private val optionDialogs =
        PlayerOptionDialogs(
            playerView = this,
            resolutions = resolutions,
            onCaptionSelected = { playerViewModel?.currentCaptionId = it },
            getVideoId = { playerCallback.getVideoId() },
        )
    private val gestureOverlay: PlayerGestureOverlay
    private lateinit var chaptersViewModel: ChaptersViewModel
    private lateinit var seekBarListener: TimeBar.OnScrubListener
    private var fullscreenGestureAnimationController: FullscreenGestureAnimationController
    private var chaptersBottomSheet: ChaptersBottomSheet? = null
    private var scrubbingTimeBar = false

    /** Objects from the parent fragment */
    private val runnableHandler = Handler(Looper.getMainLooper())
    private val timelineScheduler =
        PlaybackTimelineScheduler(HandlerDelayedTaskScheduler(runnableHandler))
    private var playerViewListener: Player.Listener? = null
    private val queueChangedListener: () -> Unit = {
        runnableHandler.post { syncQueueButtons() }
    }
    private var isControllerVisible: Boolean = false
    private var isPlayerLocked: Boolean = false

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

    private fun toggleController(show: Boolean = !isControllerFullyVisible) {
        if (show) showController() else hideController()
    }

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
        gestureOverlay =
            PlayerGestureOverlay(
                activity,
                gestureViewBinding,
                doubleTapOverlayBinding,
                runnableHandler,
            )
        playerGestureController = PlayerGestureController(activity, this)
        fullscreenGestureAnimationController =
            FullscreenGestureAnimationController(
                playerView = this,
                videoFrameView = backgroundBinding.exoContentFrame,
                onSwipeUpCompleted = {
                    if (!isFullscreen()) playerCallback.toggleFullscreen()
                },
                onSwipeDownCompleted = {
                    if (isFullscreen()) playerCallback.toggleFullscreen()
                },
            )
        setControllerVisibilityListener(
            ControllerVisibilityListener { visibility ->
                isControllerVisible = visibility == View.VISIBLE
                if (isControllerVisible) {
                    updateCurrentPosition()
                } else {
                    timelineScheduler.cancel(PlaybackTimelineScheduler.POSITION_TOKEN)
                }
            },
        )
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

        gestureOverlay.initializeProgress()

        initRewindAndForward()
        applyCaptionsStyle()
        initializeAdvancedOptions()

        // don't let the player view hide its controls automatically
        controllerShowTimeoutMs = -1
        // don't let the player view show its controls automatically
        controllerAutoShow = false

        binding.fullscreen.setOnClickListener { playerCallback.toggleFullscreen() }

        resizeMode = resizeModePref

        // prevent the controls from disappearing while scrubbing the time bar
        if (!::seekBarListener.isInitialized) {
            seekBarListener =
                object : TimeBar.OnScrubListener {
                    override fun onScrubStart(timeBar: TimeBar, position: Long) {
                        cancelHideControllerTask()
                    }

                    override fun onScrubMove(timeBar: TimeBar, position: Long) {
                        cancelHideControllerTask()

                        setCurrentChapterName(forceUpdate = true, enqueueNew = false)
                        scrubbingTimeBar = true
                    }

                    override fun onScrubStop(timeBar: TimeBar, position: Long, canceled: Boolean) {
                        enqueueHideControllerTask()

                        setCurrentChapterName(forceUpdate = true, enqueueNew = false)
                        scrubbingTimeBar = false
                    }
                }
            binding.exoProgress.addSeekBarListener(seekBarListener)
        }

        binding.autoPlay.isChecked = PlayerHelper.autoPlayEnabled

        binding.autoPlay.setOnCheckedChangeListener { _, isChecked ->
            PlayerHelper.autoPlayEnabled = isChecked
        }

        // restore the duration type from the previous session
        updateDisplayedDurationType()

        binding.duration.setOnClickListener {
            updateDisplayedDurationType(true)
        }
        binding.timeLeft.setOnClickListener {
            updateDisplayedDurationType(false)
        }
        binding.position.setOnClickListener {
            if (playerCallback.isVideoLive()) player.let { it.seekTo(it.duration) }
        }

        activity.supportFragmentManager.setFragmentResultListener(
            ChaptersBottomSheet.SEEK_TO_POSITION_REQUEST_KEY,
            findViewTreeLifecycleOwner() ?: activity,
        ) { _, bundle ->
            player.seekTo(bundle.getLong(IntentData.currentPosition))
        }

        // enable the chapters dialog in the player
        binding.chapterName.setOnClickListener {
            val sheet =
                chaptersBottomSheet
                    ?: ChaptersBottomSheet()
                        .apply {
                            arguments =
                                legacyBundleOf(
                                    IntentData.duration to player.duration.div(1000),
                                )
                        }
                        .also {
                            chaptersBottomSheet = it
                        }

            if (sheet.isVisible) {
                sheet.dismiss()
            } else {
                sheet.show(activity.supportFragmentManager)
            }
        }

        supportFragmentManager.setFragmentResultListener(
            PlayingQueueSheet.PLAYING_QUEUE_REQUEST_KEY,
            findViewTreeLifecycleOwner() ?: activity,
        ) { _, args ->
            (player as? MediaController)?.navigateVideo(
                args.getString(IntentData.videoId) ?: return@setFragmentResultListener,
            )
        }
        binding.queueToggle.setOnClickListener {
            PlayingQueueSheet().show(supportFragmentManager, null)
        }

        updateScreenPinButton()
        binding.screenPinButton.setOnClickListener {
            activity.requestScreenPin { updateScreenPinButton() }
        }

        viewLifecycleOwner.lifecycleScope.launch {
            PlaybackSession.instance.state.collect { sessionState ->
                binding.musicRemovalOverloadIndicator.isVisible = sessionState.isOverloadMuted
            }
        }

        updateMarginsByFullscreenMode()

        commonPlayerViewModel.isFullscreen.observe(viewLifecycleOwner) { isFullscreen ->
            updateTopBarMargin()

            val fullscreenDrawable =
                if (isFullscreen) R.drawable.ic_fullscreen_exit else R.drawable.ic_fullscreen
            binding.fullscreen.setImageResource(fullscreenDrawable)

            binding.exoTitle.isInvisible = !isFullscreen

            resolutions.update(isFullscreen)
        }

        binding.sbToggle.setOnClickListener { setSponsorBlockSkip(!sponsorBlockSkipEnabled) }

        PlayingQueue.addOnQueueChangedListener(queueChangedListener)
        syncQueueButtons()

        binding.playPauseBTN.setOnClickListener {
            player.togglePlayPauseState()
        }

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

        binding.playPauseBTN.setImageResource(
            PlayerHelper.getPlayPauseActionIcon(player),
        )

        binding.exoProgress.setPlayer(player)

        if (player.isPlaying) keepScreenOn = true

        // locking the player
        binding.lockPlayer.setOnClickListener {
            // change the locked/unlocked icon
            val icon = if (!isPlayerLocked) R.drawable.ic_locked else R.drawable.ic_unlocked
            val tooltip =
                if (!isPlayerLocked) {
                    R.string.tooltip_unlocked
                } else {
                    R.string.tooltip_locked
                }

            binding.lockPlayer.setImageResource(icon)
            TooltipCompat.setTooltipText(binding.lockPlayer, context.getString(tooltip))

            // show/hide all the controls
            lockPlayer(isPlayerLocked)

            // change locked status
            isPlayerLocked = !isPlayerLocked
            syncQueueButtons()

            if (isFullscreen()) toggleSystemBars(!isPlayerLocked)
        }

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

    fun detachPlayer() {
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
            setCurrentChapterName(forceUpdate = true, enqueueNew = true)
            updateCurrentPosition()
        }
    }

    override fun onDetachedFromWindow() {
        teardownPlaybackCallbacks()
        super.onDetachedFromWindow()
    }

    private fun syncQueueButtons() {
        // toggle the visibility of next and prev buttons based on queue and whether the player view
        // is locked
        binding.skipPrev.isInvisible = !PlayingQueue.hasPrev() || isPlayerLocked
        binding.skipNext.isInvisible = !PlayingQueue.hasNext() || isPlayerLocked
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
        val durationString = DateUtils.formatElapsedTime(duration)

        binding.duration.text =
            if (durationWithoutSegments < duration) {
                "$durationString (${DateUtils.formatElapsedTime(durationWithoutSegments)})"
            } else {
                durationString
            }
    }

    fun resetSponsorBlockSkip() = setSponsorBlockSkip(true)

    private fun setSponsorBlockSkip(enabled: Boolean) {
        sponsorBlockSkipEnabled = enabled
        binding.sbToggle.setImageResource(
            if (enabled) R.drawable.ic_sb_enabled else R.drawable.ic_sb_disabled,
        )
        onSponsorBlockSkipChanged()
    }

    /**
     * Set the name of the video chapter in the [CustomExoPlayerView]
     *
     * @param forceUpdate Update the current chapter name no matter if the seek bar is scrubbed
     * @param enqueueNew schedule an update at the next chapter boundary timestamp
     */
    fun setCurrentChapterName(forceUpdate: Boolean = false, enqueueNew: Boolean = true) {
        val player =
            player
                ?: run {
                    timelineScheduler.cancel(PlaybackTimelineScheduler.CHAPTER_TOKEN)
                    return
                }
        if (!::chaptersViewModel.isInitialized) return
        val chapters = chaptersViewModel.chapters

        binding.chapterName.isInvisible = chapters.isEmpty()

        // the following logic to set the chapter title can be skipped if no chapters are available
        if (chapters.isEmpty()) {
            timelineScheduler.cancel(PlaybackTimelineScheduler.CHAPTER_TOKEN)
            return
        }

        val currentIndex =
            timelineScheduler.evaluateAndScheduleChapters(
                currentPositionMs = player.currentPosition,
                playbackSpeed = player.playbackParameters.speed,
                isPlaying = enqueueNew && player.isPlaying,
                isViewAttached = isAttachedToWindow,
                chapters = chapters,
                onReschedule = { setCurrentChapterName() },
            )

        // if the user is scrubbing the time bar, don't update
        if (scrubbingTimeBar && !forceUpdate) return

        val newChapterName = currentIndex?.let { chapters[it].title.trim() }.orEmpty()

        chaptersViewModel.currentChapterIndex.updateIfChanged(currentIndex ?: -1)

        // change the chapter name textView text to the chapterName
        if (newChapterName != binding.chapterName.text) {
            binding.chapterName.text = newChapterName
        }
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
        binding.timeLeft.isVisible = shouldShowTimeLeft
        binding.duration.isGone = shouldShowTimeLeft
    }

    private fun enqueueHideControllerTask() {
        runnableHandler.postDelayed(AUTO_HIDE_CONTROLLER_DELAY, HIDE_CONTROLLER_TOKEN) {
            hideController()
        }
    }

    private fun cancelHideControllerTask() {
        runnableHandler.removeCallbacksAndMessages(HIDE_CONTROLLER_TOKEN)
    }

    override fun hideController() {
        // remove the callback to hide the controller
        cancelHideControllerTask()
        isControllerVisible = false
        timelineScheduler.cancel(PlaybackTimelineScheduler.POSITION_TOKEN)
        super.hideController()
        backgroundBinding.exoControlsBackground.animate().alpha(0f).setDuration(500).start()

        if (isFullscreen()) {
            toggleSystemBars(false)
        }
    }

    private fun updateScreenPinButton() {
        val enabled = AccessControl.instance.policy.screenPinEnabled
        binding.screenPinButton.isVisible = enabled
        if (enabled) {
            val pinned = ScreenPinHelper.isPinned(context)
            binding.screenPinButton.setImageResource(
                if (pinned) R.drawable.ic_pinned else R.drawable.ic_pin,
            )
            binding.screenPinButton.tooltipText =
                context.getString(
                    if (pinned) R.string.screen_pinned else R.string.screen_pin,
                )
        }
    }

    override fun showController() {
        updateScreenPinButton()
        // remove the previous callback from the queue to prevent a flashing behavior
        cancelHideControllerTask()
        // automatically hide the controller after 2 seconds
        enqueueHideControllerTask()
        super.showController()
        isControllerVisible = true
        updateCurrentPosition()
        backgroundBinding.exoControlsBackground.animate().alpha(1f).setDuration(200).start()

        if (isFullscreen() && !isPlayerLocked) {
            toggleSystemBars(true)
        }
    }

    fun showControllerPermanently() {
        // remove the previous callback from the queue to prevent a flashing behavior
        cancelHideControllerTask()
        super.showController()
        isControllerVisible = true
        updateCurrentPosition()
    }

    private fun initRewindAndForward() {
        val seekIncrementText = (PlayerHelper.seekIncrement / 1000).toString()
        listOf(
                doubleTapOverlayBinding.rewindLayout.rewindTV,
                doubleTapOverlayBinding.forwardLayout.forwardTV,
                binding.seekButtonForward.forwardTV,
                binding.seekButtonRewind.rewindTV,
            )
            .forEach {
                it.text = seekIncrementText
            }
        binding.seekButtonForward.forwardBTN.setOnClickListener {
            player?.seekBy(PlayerHelper.seekIncrement)
        }
        binding.seekButtonRewind.rewindBTN.setOnClickListener {
            player?.seekBy(-PlayerHelper.seekIncrement)
        }

        if (!PlayerHelper.doubleTapToSeek) {
            binding.seekButtonForward.forwardBTN.isVisible = !isPlayerLocked
            binding.seekButtonRewind.rewindBTN.isVisible = !isPlayerLocked
        }
    }

    private fun initializeAdvancedOptions() {
        binding.toggleOptions.setOnClickListener {
            optionDialogs.showMenu()
        }
    }

    // lock the player
    private fun lockPlayer(isLocked: Boolean) {
        // isLocked is the current (old) state of the player lock
        binding.exoTopBarRight.isVisible = isLocked
        binding.exoCenterControls.isVisible = isLocked
        binding.bottomBar.isVisible = isLocked
        binding.closeImageButton.isVisible = isLocked
        binding.exoTitle.isVisible = isLocked
        binding.playPauseBTN.isVisible = isLocked

        if (!PlayerHelper.doubleTapToSeek) {
            binding.seekButtonRewind.rewindBTN.isVisible = isLocked
            binding.seekButtonForward.forwardBTN.isVisible = isLocked
        }

        // hide the dimming background overlay if locked
        backgroundBinding.exoControlsBackground.setBackgroundColor(
            if (isLocked) {
                ContextCompat.getColor(
                    context,
                    androidx.media3.ui.R.color.exo_black_opacity_60,
                )
            } else {
                Color.TRANSPARENT
            },
        )

        // disable tap and swipe gesture if the player is locked
        playerGestureController.areControlsLocked = !isLocked
    }

    private fun rewind() {
        player?.seekBy(-PlayerHelper.seekIncrement)
        gestureOverlay.showRewind()
    }

    private fun forward() {
        player?.seekBy(PlayerHelper.seekIncrement)
        gestureOverlay.showForward()
    }

    override fun onPlaybackSpeedClicked() = optionDialogs.onPlaybackSpeedClicked()

    override fun onResizeModeClicked() = optionDialogs.onResizeModeClicked()

    override fun setResizeMode(resizeMode: Int) {
        super.setResizeMode(resizeMode)
        // automatically remember the resize mode for the next session
        resizeModePref = resizeMode
    }

    override fun onRepeatModeClicked() = optionDialogs.onRepeatModeClicked()

    override fun onSleepTimerClicked() = optionDialogs.onSleepTimerClicked()

    override fun onCaptionsClicked() = optionDialogs.onCaptionsClicked()

    fun updateCurrentSubtitle(trackId: String?) {
        val player = player as? MediaController ?: return

        player.sendCustomCommand(
            AbstractPlayerService.runPlayerActionCommand,
            legacyBundleOf(
                PlayerCommand.SET_CAPTION_TRACK.name to trackId,
            ),
        )
    }

    override fun onQualityClicked() = resolutions.onQualityClicked()

    fun setToDefaultResolution() = resolutions.setToDefault()

    override fun onAudioStreamClicked() = optionDialogs.onAudioStreamClicked()

    override fun onStatsClicked() = optionDialogs.onStatsClicked()

    fun isFullscreen() = commonPlayerViewModel?.isFullscreen?.value ?: false

    override fun onConfigurationChanged(newConfig: Configuration?) {
        super.onConfigurationChanged(newConfig)

        updateMarginsByFullscreenMode()
    }

    /** Updates the margins according to the current orientation and fullscreen mode */
    fun updateMarginsByFullscreenMode() {
        // add a larger bottom margin to the time bar in landscape mode
        binding.exoProgress.updateLayoutParams<MarginLayoutParams> {
            bottomMargin = (if (isFullscreen()) 20f else 0f).dpToPx()
        }

        updateTopBarMargin()

        // don't add extra padding if there's no cutout and no margin set that would need to be
        // undone
        if (!activity.hasCutout && binding.topBar.marginStart == LANDSCAPE_MARGIN_HORIZONTAL_NONE)
            return

        // add a margin to the top and the bottom bar in landscape mode for notches
        val isForcedLandscape =
            activity.requestedOrientation == ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
        val isInLandscape =
            resources.configuration.orientation == Configuration.ORIENTATION_LANDSCAPE
        val horizontalMargin =
            if (isFullscreen() && (isInLandscape || isForcedLandscape)) LANDSCAPE_MARGIN_HORIZONTAL
            else LANDSCAPE_MARGIN_HORIZONTAL_NONE

        listOf(binding.topBar, binding.bottomBar).forEach {
            it.updateLayoutParams<MarginLayoutParams> {
                marginStart = horizontalMargin
                marginEnd = horizontalMargin
            }
        }

        binding.fullscreen.layoutParams =
            (binding.fullscreen.layoutParams as MarginLayoutParams).apply {
                if (isFullscreen()) {
                    // Add extra bottom margin in fullscreen mode
                    bottomMargin =
                        resources.getDimensionPixelSize(R.dimen.fullscreen_button_margin_bottom)
                    marginEnd =
                        resources.getDimensionPixelSize(R.dimen.fullscreen_button_margin_end)
                } else {
                    // Reset to default margin
                    bottomMargin =
                        resources.getDimensionPixelSize(R.dimen.normal_button_margin_bottom)
                    marginEnd = resources.getDimensionPixelSize(R.dimen.normal_button_margin_end)
                }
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
        val position = currentPositionMs / 1000
        val duration = currentPlayer.duration.takeIf { it != C.TIME_UNSET }?.div(1000) ?: 0
        val timeLeft = duration - position

        binding.position.text =
            if (playerCallback.isVideoLive()) context.getString(R.string.live)
            else
                DateUtils.formatElapsedTime(
                    position,
                )
        binding.timeLeft.text = "-${DateUtils.formatElapsedTime(timeLeft)}"

        timelineScheduler.evaluateAndSchedulePosition(
            currentPositionMs = currentPositionMs,
            playbackSpeed = currentPlayer.playbackParameters.speed,
            isPlaying = currentPlayer.isPlaying,
            isViewActive = isAttachedToWindow && (isControllerVisible || isControllerFullyVisible),
            onReschedule = this::updateCurrentPosition,
        )
    }

    /** Add extra margin to the top bar to not overlap the status bar. */
    fun updateTopBarMargin() {
        binding.topBar.updateLayoutParams<MarginLayoutParams> {
            topMargin = (if (isFullscreen()) 18f else 0f).dpToPx()
        }
    }

    override fun onSingleTap(areControlsLocked: Boolean) {
        if (areControlsLocked) {
            // keep showing the 'locked' icon
            toggleController(true)
            return
        }
        toggleController()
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

        if (isControllerFullyVisible) hideController()
        gestureOverlay.updateBrightness(distanceY)
    }

    override fun onSwipeRightScreen(distanceY: Float, positionY: Float) {
        if (!PlayerHelper.swipeGestureEnabled) {
            if (PlayerHelper.fullscreenGesturesEnabled) onSwipeCenterScreen(distanceY, positionY)
            return
        }

        if (isControllerFullyVisible) hideController()
        gestureOverlay.updateVolume(distanceY)
    }

    override fun onSwipeCenterScreen(distanceY: Float, positionY: Float) {
        if (!PlayerHelper.fullscreenGesturesEnabled) return
        fullscreenGestureAnimationController.onSwipe(distanceY, positionY)
    }

    override fun onSwipeEnd() {
        fullscreenGestureAnimationController.onSwipeEnd()
        gestureOverlay.hideProgress()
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

        backgroundBinding.fastForwardView.isVisible = true
        val player = player ?: return

        // using the fast forward action wouldn't change anything in this case
        if (player.playbackParameters.speed >= PlayerHelper.MAXIMUM_PLAYBACK_SPEED) {
            return
        }

        val newSpeed = PlaybackSession.instance.beginLongPressFastForward()
        player.playbackParameters = PlaybackParameters(newSpeed, player.playbackParameters.pitch)
    }

    override fun onLongPressEnd() {
        if (!PlayerHelper.longPressFastForward) return

        backgroundBinding.fastForwardView.isGone = true

        val player = player ?: return
        val restoredSpeed = PlaybackSession.instance.endLongPressFastForward()
        player.playbackParameters =
            PlaybackParameters(restoredSpeed, player.playbackParameters.pitch)
    }

    override fun onFullscreenChange(isFullscreen: Boolean) {
        if (isFullscreen) {
            if (PlayerHelper.swipeGestureEnabled) {
                gestureOverlay.brightnessHelper.restoreSavedBrightness()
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
                gestureOverlay.brightnessHelper.resetToSystemBrightness()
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
        if (isControllerFullyVisible) {
            cancelHideControllerTask()
            enqueueHideControllerTask()
        }
        return super.onInterceptTouchEvent(ev)
    }

    override fun onTouchEvent(event: MotionEvent?): Boolean {
        if (event == null) return false
        if (!useController) return false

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
            binding.playPauseBTN.setImageResource(
                PlayerHelper.getPlayPauseActionIcon(player),
            )

            // keep screen on if the video is playing
            keepScreenOn = player.isPlaying == true
        }

        if (events.contains(Player.EVENT_RENDERED_FIRST_FRAME)) {
            // if the video is not starting automatically, show the controller
            if (!PlayerHelper.playAutomatically) showControllerPermanently()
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
            setCurrentChapterName(forceUpdate = true, enqueueNew = true)
            updateCurrentPosition()
        }

        updateDisplayedDuration()
    }

    fun getWindow(): Window = currentWindow ?: activity.window

    companion object {
        private const val HIDE_CONTROLLER_TOKEN = "hideController"

        private const val SUBTITLE_BOTTOM_PADDING_FRACTION = 0.158f
        private const val AUTO_HIDE_CONTROLLER_DELAY = 2000L
        private val LANDSCAPE_MARGIN_HORIZONTAL = 20f.dpToPx()
        private val LANDSCAPE_MARGIN_HORIZONTAL_NONE = 0f.dpToPx()
    }
}
