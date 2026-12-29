package com.github.libretube.desktop.player

import androidx.compose.runtime.Composable
import androidx.compose.runtime.NonRestartableComposable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.unit.Dp
import com.github.libretube.constants.PreferenceKeys
import com.github.libretube.data.settings.SettingsStore
import com.github.libretube.db.obj.DownloadWithItems
import com.github.libretube.domain.DomainRuntime
import com.github.libretube.domain.PlaybackQueue
import com.github.libretube.domain.SegmentSource
import com.github.libretube.domain.WatchProgress
import com.github.libretube.player.PlaybackSession
import com.github.libretube.player.PlaybackStreamResolver
import com.github.libretube.repo.RoomWatchStateStore
import com.github.libretube.repo.UserDataRepository
import com.github.libretube.shared.ui.app.Outside
import com.github.libretube.shared.ui.app.PlayRequest
import com.github.libretube.shared.ui.audio.PlayAction
import com.github.libretube.shared.ui.browse.MediaImages
import com.github.libretube.shared.ui.controls.ScreenPinState
import com.github.libretube.shared.ui.controls.VideoAction
import com.github.libretube.shared.ui.controls.VideoControlsController
import com.github.libretube.shared.ui.controls.VideoControlsState
import com.github.libretube.shared.ui.miniplayer.PlayerFrameHost
import com.github.libretube.shared.ui.miniplayer.PlayerPosition
import com.github.libretube.shared.ui.player.PlaybackController
import com.github.libretube.shared.ui.player.PlayerSheet
import com.github.libretube.shared.ui.player.PlayerSheetHost
import com.github.libretube.shared.ui.player.QueueController
import com.github.libretube.util.AccessControl
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

/**
 * Desktop video player overlay UI slot: owns fullscreen/theater/PiP/sheet/controls state and
 * delegates playback execution, resolution, watch history, and session sync to
 * [DesktopPlaybackCoordinator]. Screen Pin stays [ScreenPinState.HIDDEN] (ADR-0006).
 */
@Suppress(
    "TooManyFunctions",
    "LongParameterList",
) // Layer surface mirrors Android VideoPlayerLayer.
class DesktopPlayerLayer(
    scope: CoroutineScope,
    settings: SettingsStore,
    private val outside: Outside,
    images: MediaImages?,
    addQueueToPlaylist: () -> Unit = {
        outside.notify("Playlists aren't available here")
    },
    accessControl: AccessControl = AccessControl.instance,
    io: CoroutineDispatcher = Dispatchers.IO,
    findDownload: suspend (String) -> DownloadWithItems? = { videoId ->
        DomainRuntime.database().downloadDao().findById(videoId)
    },
    hooks: DesktopPlayerHooks = DesktopPlayerHooks(),
    userData: () -> UserDataRepository = { UserDataRepository.instance },
) {
    val position = PlayerPosition()
    val controls = VideoControlsController(scope)

    private val preferences = DesktopPlaybackSettings(settings)
    private val resolver = PlaybackStreamResolver()
    private val itemResolver =
        DesktopItemResolver(
            resolver = resolver,
            findDownload = findDownload,
            isChannelAllowed = { accessControl.snapshot().isChannelAllowed(it) },
            defaultMaxHeight = preferences::maxHeight,
            wantsLowestAudio = preferences::wantsLowestAudio,
        )
    private val session =
        PlaybackSession(
            isMusicRemovalEnabledForChannel = accessControl::isMusicRemovalEnabledForChannel,
            musicRemovalRevision = accessControl.musicRemovalRevision,
            readPreferredSpeed = {
                settings.getString(PreferenceKeys.PLAYBACK_SPEED, "1").toFloatOrNull() ?: 1f
            },
            writePreferredSpeed = {
                settings.putString(PreferenceKeys.PLAYBACK_SPEED, it.toString())
            },
        )
    private val watchProgress = WatchProgress(scope, { settings }, io, userData)

    val player: DesktopPlayer =
        DesktopPlayer(
            engineFactory = {
                runCatching { createDesktopMusicRemovalEngine() }
                    .onFailure { System.err.println("Music Removal unavailable: $it") }
                    .getOrNull()
            },
            output = LazyPcmSink(::createDesktopPcmSink),
            recoveryFor = itemResolver::recoveryFor,
            onItemEnded = { item -> scope.launch { coordinator.onItemEnded(item) } },
            onItemFailed = { played -> scope.launch { coordinator.onStreamLost(played) } },
        )

    private val coordinator: DesktopPlaybackCoordinator =
        DesktopPlaybackCoordinator(
            scope = scope,
            engine = player,
            session = session,
            itemResolver = itemResolver,
            watchProgress = watchProgress,
            preferences = preferences,
            io = io,
            callbacks =
                DesktopCoordinatorCallbacks(
                    onOpening = {
                        isOpen = true
                        position.maximize()
                        controls.enable(true)
                    },
                    onResolved = { request, resolved ->
                        captions.clear()
                        resolved.choices?.let(options::bindResolved) ?: options.clear()
                        videoSession.onVideoResolved(
                            request.videoId,
                            resolved.streams,
                            resolved.isOffline,
                        )
                        segments.load(request.videoId, resolved.isOffline)
                    },
                    onPlayFailed = ::failPlay,
                    onControlsChanged = { syncControls() },
                    onStarted = {
                        syncControls(isMini = false)
                        controls.show()
                    },
                    onStreamLost = {
                        outside.notify("Lost the connection to the video. Press play to try again.")
                        syncControls()
                    },
                    isVideoVisible = { countdown.isVideoVisible },
                ),
        )

    val playback: PlaybackController = coordinator
    val captions = DesktopCaptions(scope)

    internal val videoSession =
        DesktopVideoSession(
            scope = scope,
            settings = settings,
            outside = outside,
            images = images,
            hooks = hooks,
            accessControl = accessControl,
            io = io,
            onPlay = ::play,
            onSeek = ::seekAsync,
            onMinimize = ::minimize,
            onEnterPip = ::togglePictureInPicture,
            currentFrame = { player.frame },
            currentItemId = { player.currentItem?.id },
            onOpenCommentsTab = { commentsTabSignal++ },
            isAudioOnly = { player.currentItem?.isAudioOnly == true },
            onPlayAs = { audioOnly -> coordinator.replay(player.positionMs, audioOnly) },
        )

    val segments =
        DesktopSponsorBlock(
            scope = scope,
            source = SegmentSource(io),
            seekTo = ::seekAsync,
            onChanged = { videoSession.details.setLabel(it.label) },
        )

    val options =
        DesktopVideoOptions(
            outside,
            onQualitySelected = coordinator::switchQuality,
            onCaptionSelected = captions::select,
            onAudioSelected = coordinator::switchAudioTrack,
            captionLanguage = preferences::captionLanguage,
        )

    val timer = DesktopSleepTimer(player)
    val queue =
        QueueController(scope, accessControl, RoomWatchStateStore) {
            outside.notify(it.message ?: "Queue error")
        }

    var isOpen by mutableStateOf(false)
        private set

    var isFullscreen by mutableStateOf(false)
        private set

    var isTheater by mutableStateOf(false)
        private set

    var isPictureInPicture by mutableStateOf(false)
        private set

    var commentsTabSignal by mutableIntStateOf(0)
        private set

    var sheet by mutableStateOf<PlayerSheet?>(null)

    var showsTimeLeft by mutableStateOf(false)
        private set

    val controlsHost =
        DesktopVideoControlsHost(
            player = player,
            callbacks =
                DesktopControlsCallbacks(
                    onClose = ::close,
                    onPlayPrevious = coordinator::playPrevious,
                    onPlayNext = coordinator::playNext,
                    onToggleFullscreen = ::toggleFullscreen,
                    onToggleTimeLeft = ::toggleTimeLeft,
                    onToggleAutoplay = ::toggleAutoplay,
                    onOpenSheet = { sheet = it },
                    onToggleSponsorBlock = segments::toggle,
                    onSkipSegment = segments::skip,
                ),
            seekMillis = preferences::seekMillis,
            onSeek = ::seekAsync,
            onResumeOrReplay = coordinator::resumeOrReplay,
        )

    val frameHost =
        object : PlayerFrameHost {
            override fun onMoved(progress: Float) = Unit

            override fun onSettled(isMini: Boolean) {
                syncControls(isMini = isMini)
            }

            override fun onClosed() = close()
        }

    val sheetHost: PlayerSheetHost =
        PlayerSheetHost(
            controller = playback,
            video = options,
            timer = timer,
            queue = queue,
            images = images,
            addQueueToPlaylist = addQueueToPlaylist,
        )

    internal val countdown =
        DesktopCountdown(
            scope,
            controls.countdown,
            { isPictureInPicture },
            coordinator::endCountdown,
        )

    val fills: Boolean
        get() = isOpen && (isFullscreen || isPictureInPicture)

    fun play(request: PlayRequest) = coordinator.play(request)

    fun seekAsync(positionMs: Long) = coordinator.seekAsync(positionMs)

    fun close() {
        isOpen = false
        isFullscreen = false
        isTheater = false
        isPictureInPicture = false
        sheet = null
        options.clear()
        captions.clear()
        segments.clear()
        videoSession.clear()
        timer.stop()
        coordinator.stopAndSave()
        controls.enable(false)
        position.place(mini = true)
        syncControls(isMini = true)
    }

    fun dispose() {
        timer.stop()
        captions.clear()
        segments.clear()
        coordinator.dispose()
        queue.close()
    }

    fun toggleTimeLeft() {
        showsTimeLeft = !showsTimeLeft
        syncControls()
    }

    private fun toggleAutoplay() {
        val queue = PlaybackQueue.instance
        queue.isAutoplayOn = !queue.isAutoplayOn
        syncControls()
    }

    fun toggleTheater() {
        if (!isOpen) return
        isTheater = !isTheater
    }

    fun minimize() {
        if (!isOpen) return
        isFullscreen = false
        position.place(mini = true)
        syncControls(isMini = true)
    }

    fun maximize() {
        if (!isOpen) return
        isPictureInPicture = false
        position.place(mini = false)
        videoSession.onShown()
        syncControls(isMini = false)
    }

    fun toggleFullscreen() {
        if (!isOpen) return
        isPictureInPicture = false
        isFullscreen = !isFullscreen
        if (isFullscreen) position.maximize()
        syncControls()
    }

    fun applyFullscreen(on: Boolean) {
        if (!isOpen) return
        if (on) isPictureInPicture = false
        isFullscreen = on
        if (on) position.maximize()
        syncControls()
    }

    fun togglePictureInPicture() {
        if (!isOpen) return
        isFullscreen = false
        isPictureInPicture = !isPictureInPicture
        if (isPictureInPicture) position.minimize()
        syncControls()
    }

    fun exitPictureInPicture() {
        isPictureInPicture = false
        syncControls()
    }

    /** @return whether the shortcut was handled (so the browse Escape path can yield). */
    fun handleShortcut(shortcut: PlayerShortcut): Boolean {
        if (!isOpen) return false
        val handled =
            when (shortcut) {
                PlayerShortcut.ExitOverlay -> exitOverlay()
                else -> {
                    val state = session.state.value
                    applyShortcut(shortcut, state.preferredSpeed, state.isMusicRemovalEnabled)
                    true
                }
            }
        if (handled) {
            if (shortcut != PlayerShortcut.ExitOverlay) controls.show()
            syncControls()
        }
        return handled
    }

    @Composable
    @NonRestartableComposable
    fun Content(bottom: Dp) {
        DesktopPlayerContent(this, bottom)
    }

    fun syncControls(isMini: Boolean = position.isMini) {
        captions.sync(player.positionMs)
        segments.sync(player.positionMs)
        controls.update { controlsState(isMini) }
        controls.enable(isOpen && !isMini && !isPictureInPicture)
    }

    private fun failPlay(error: Throwable) {
        outside.notify(error.message ?: "Could not play video")
        close()
    }

    private fun controlsState(isMini: Boolean): VideoControlsState {
        val item = player.currentItem
        return VideoControlsState(
            title = item?.title.orEmpty(),
            playAction = playActionFor(item),
            positionMillis = player.positionMs,
            durationMillis = player.durationMs,
            shortenedMillis = null,
            hasPrevious = controlsHost.hasPrevious(),
            hasNext = controlsHost.hasNext(),
            seekSeconds = controlsHost.seekMillis() / MS_PER_SECOND,
            playsNext = PlaybackQueue.instance.isAutoplayOn,
            screenPin = ScreenPinState.HIDDEN,
            isMuted = player.overloadMuted,
            isMusicRemovalUnavailable = player.musicRemovalUnavailable,
            isFullscreen = isFullscreen,
            isLoading = isOpen && item == null && !coordinator.waitsForRetry,
            isMini = isMini,
            isInPictureInPicture = isPictureInPicture,
            showsTimeLeft = showsTimeLeft,
            canSkipSegment = segments.canSkip,
            sponsorBlock = segments.segments.switch,
            showLockButton = false,
            volume = player.volume,
            isUserMuted = player.userMuted,
            hasCaptions = options.captions.isNotEmpty(),
            speedLabel = formatDesktopSpeed(playback.speed.effective),
        )
    }

    private fun playActionFor(item: DesktopMediaItem?): PlayAction =
        when {
            item == null -> PlayAction.PLAY
            player.isPlaying -> PlayAction.PAUSE
            player.positionMs >= player.durationMs && player.durationMs > 0 -> PlayAction.RESTART
            else -> PlayAction.PLAY
        }

    private fun applyShortcut(
        shortcut: PlayerShortcut,
        preferredSpeed: Float,
        removesMusic: Boolean,
    ) {
        when (shortcut) {
            PlayerShortcut.TogglePlay -> controlsHost.run(VideoAction.TOGGLE_PLAYING)
            PlayerShortcut.SeekBack -> controlsHost.run(VideoAction.REWIND)
            PlayerShortcut.SeekForward -> controlsHost.run(VideoAction.FORWARD)
            PlayerShortcut.VolumeUp ->
                player.setVolume(player.volume + DesktopPlayerShortcuts.VolumeStep)
            PlayerShortcut.VolumeDown ->
                player.setVolume(player.volume - DesktopPlayerShortcuts.VolumeStep)
            PlayerShortcut.ToggleFullscreen -> toggleFullscreen()
            PlayerShortcut.ToggleTheater -> toggleTheater()
            PlayerShortcut.ToggleMute -> player.toggleUserMute()
            PlayerShortcut.TogglePictureInPicture -> togglePictureInPicture()
            else -> applySpeedOrSeekShortcut(shortcut, preferredSpeed, removesMusic)
        }
    }

    private fun applySpeedOrSeekShortcut(
        shortcut: PlayerShortcut,
        preferredSpeed: Float,
        removesMusic: Boolean,
    ) {
        when (shortcut) {
            PlayerShortcut.SpeedUp ->
                playback.choosePreferredSpeed(
                    DesktopPlayerShortcuts.steppedSpeed(preferredSpeed, up = true, removesMusic),
                )
            PlayerShortcut.SpeedDown ->
                playback.choosePreferredSpeed(
                    DesktopPlayerShortcuts.steppedSpeed(preferredSpeed, up = false, removesMusic),
                )
            is PlayerShortcut.SeekPercent ->
                if (player.durationMs > 0L) {
                    seekAsync((player.durationMs * shortcut.digit) / PERCENT_DIVISOR)
                }
            else -> Unit
        }
    }

    private fun exitOverlay(): Boolean =
        when {
            isPictureInPicture -> {
                exitPictureInPicture()
                true
            }
            isFullscreen -> {
                applyFullscreen(false)
                true
            }
            else -> false
        }

    private companion object {
        const val MS_PER_SECOND = 1_000L
        const val PERCENT_DIVISOR = 10L
    }
}

internal fun formatDesktopSpeed(speed: Float): String {
    val text = if (speed % 1f == 0f) speed.toInt().toString() else speed.toString()
    return "${text}×"
}
