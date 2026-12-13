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
import com.github.libretube.extensions.toID
import com.github.libretube.player.PlaybackSession
import com.github.libretube.player.PlaybackStreamResolver
import com.github.libretube.repo.RoomWatchStateStore
import com.github.libretube.repo.UserDataRepository
import com.github.libretube.shared.ui.app.Outside
import com.github.libretube.shared.ui.app.PlayRequest
import com.github.libretube.shared.ui.audio.PlayAction
import com.github.libretube.shared.ui.browse.MediaImages
import com.github.libretube.shared.ui.controls.ScreenPinState
import com.github.libretube.shared.ui.controls.VideoControlsController
import com.github.libretube.shared.ui.controls.VideoControlsState
import com.github.libretube.shared.ui.miniplayer.PlayerFrameHost
import com.github.libretube.shared.ui.miniplayer.PlayerPosition
import com.github.libretube.shared.ui.player.PlayerSheet
import com.github.libretube.shared.ui.player.PlayerSheetHost
import com.github.libretube.shared.ui.player.QueueController
import com.github.libretube.util.AccessControl
import com.github.libretube.util.PlayingQueue
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import kotlin.coroutines.cancellation.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Desktop video player slot: owns [DesktopPlayer], shared controllers, and the [PlayerFrame] UI
 * (full + mini). Screen Pin stays [ScreenPinState.HIDDEN]; PiP is an always-on-top companion
 * window.
 */
@Suppress(
    "TooManyFunctions",
    "LongParameterList",
) // Layer surface mirrors Android VideoPlayerLayer.
class DesktopPlayerLayer(
    private val scope: CoroutineScope,
    settings: SettingsStore,
    private val outside: Outside,
    images: MediaImages?,
    addQueueToPlaylist: () -> Unit = {
        outside.notify("Playlists aren't available here")
    },
    private val accessControl: AccessControl = AccessControl.instance,
    private val io: CoroutineDispatcher = Dispatchers.IO,
    findDownload: suspend (String) -> DownloadWithItems? = { videoId ->
        DomainRuntime.database().downloadDao().findById(videoId)
    },
    private val hooks: DesktopPlayerHooks = DesktopPlayerHooks(),
    userData: () -> UserDataRepository = { UserDataRepository.instance },
) {
    private val watchHistory = DesktopWatchHistory(scope, settings, io, userData)
    private val playerExecutor = Executors.newSingleThreadExecutor { runnable ->
        Thread(runnable, "tubik-player-cmd").apply { isDaemon = true }
    }
    private val playerDispatcher = playerExecutor.asCoroutineDispatcher()
    private var seekJob: Job? = null

    val position = PlayerPosition()
    val controls = VideoControlsController(scope)

    private val resolver = PlaybackStreamResolver()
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

    val player =
        DesktopPlayer(
            engineFactory = {
                runCatching { createDesktopMusicRemovalEngine() }
                    .onFailure { System.err.println("Music Removal unavailable: $it") }
                    .getOrNull()
            },
            output = LazyPcmSink(::createDesktopPcmSink),
            resolver = resolver,
            onItemEnded = { item -> scope.launch { onEnded(item) } },
            onItemFailed = { scope.launch { onStreamLost() } },
        )

    val playback =
        DesktopPlaybackController(scope, player, session) { id ->
            play(PlayRequest(id, keepQueue = true))
        }

    val captions = DesktopCaptions(scope)
    internal val videoSession: DesktopVideoSession

    val segments =
        DesktopSponsorBlock(
            scope = scope,
            seekTo = player::seekTo,
            io = io,
            onSegmentsLoaded = { loaded -> videoSession.onSegmentsLoaded(loaded) },
        )

    init {
        videoSession =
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
                onPlayAudioOnly = ::restartAudioOnly,
            )
    }

    val options =
        DesktopVideoOptions(
            outside,
            onQualitySelected = { height ->
                player.setMaxHeight(height)
                player.currentItem?.id?.let { id ->
                    scope.launch { restartCurrent(id, player.positionMs) }
                }
            },
            onCaptionSelected = captions::select,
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

    private var ownerChannelId: String? = null

    val controlsHost =
        DesktopVideoControlsHost(
            player = player,
            callbacks =
                DesktopControlsCallbacks(
                    onClose = ::close,
                    onPlayPrevious = {
                        PlayingQueue.getPrev()?.let { play(PlayRequest(it, keepQueue = true)) }
                    },
                    onPlayNext = {
                        PlayingQueue.getNext()?.let { play(PlayRequest(it, keepQueue = true)) }
                    },
                    onToggleFullscreen = ::toggleFullscreen,
                    onToggleTimeLeft = ::toggleTimeLeft,
                    onOpenSheet = { sheet = it },
                    onToggleSponsorBlock = segments::toggleSkipEnabled,
                    onSkipSegment = segments::skip,
                ),
            onSeek = ::seekAsync,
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

    val fills: Boolean
        get() = isOpen && (isFullscreen || isPictureInPicture)

    fun play(request: PlayRequest) {
        scope.launch { start(request) }
    }

    /** Seeks; after a lost stream, plays the video again from [positionMs] instead. */
    fun seekAsync(positionMs: Long) {
        if (player.streamFailed) return replay(positionMs)
        seekJob?.cancel()
        seekJob = scope.launch {
            withContext(playerDispatcher) { player.seekTo(positionMs) }
            syncControls()
        }
    }

    fun close() {
        saveWatchPosition()
        seekJob?.cancel()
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
        scope.launch(playerDispatcher) { player.stop() }
        controls.enable(false)
        position.place(mini = true)
        syncControls(isMini = true)
    }

    fun dispose() {
        seekJob?.cancel()
        timer.stop()
        captions.clear()
        segments.clear()
        playerDispatcher.close()
        playerExecutor.shutdown()
        playerExecutor.awaitTermination(DISPOSE_TIMEOUT_SECONDS, TimeUnit.SECONDS)
        player.close()
        queue.close()
    }

    fun toggleTimeLeft() {
        showsTimeLeft = !showsTimeLeft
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
                    applyDesktopShortcut(
                        shortcut,
                        state.preferredSpeed,
                        state.isMusicRemovalEnabled,
                    )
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
        val item = player.currentItem
        captions.sync(player.positionMs)
        segments.sync(player.positionMs)
        controls.update {
            VideoControlsState(
                title = item?.title.orEmpty(),
                playAction = playActionFor(item),
                positionMillis = player.positionMs,
                durationMillis = player.durationMs,
                shortenedMillis = null,
                hasPrevious = controlsHost.hasPrevious(),
                hasNext = controlsHost.hasNext(),
                seekSeconds = DesktopVideoControlsHost.DEFAULT_SEEK_MS / 1000L,
                playsNext = controlsHost.playsNext,
                screenPin = ScreenPinState.HIDDEN,
                isMuted = player.overloadMuted,
                isMusicRemovalUnavailable = player.musicRemovalUnavailable,
                isFullscreen = isFullscreen,
                isLoading = isOpen && item == null,
                isMini = isMini,
                isInPictureInPicture = isPictureInPicture,
                showsTimeLeft = showsTimeLeft,
                canSkipSegment = segments.canSkip,
                sponsorBlock = segments.skipEnabled,
                showLockButton = false,
                volume = player.volume,
                isUserMuted = player.userMuted,
                hasCaptions = options.captions.isNotEmpty(),
                speedLabel = formatDesktopSpeed(playback.speed.effective),
            )
        }
        controls.enable(isOpen && !isMini && !isPictureInPicture)
    }

    private fun playActionFor(item: DesktopMediaItem?): PlayAction =
        when {
            item == null -> PlayAction.PLAY
            player.isPlaying -> PlayAction.PAUSE
            player.positionMs >= player.durationMs && player.durationMs > 0 -> PlayAction.RESTART
            else -> PlayAction.PLAY
        }

    private val itemResolver =
        DesktopItemResolver(resolver, options, { player.maxHeight }, findDownload) {
            accessControl.snapshot().isChannelAllowed(it)
        }

    private suspend fun start(request: PlayRequest) {
        saveWatchPosition()
        if (!request.keepQueue) PlayingQueue.clear()
        isOpen = true
        position.maximize()
        controls.enable(true)
        ownerChannelId = request.ownerChannelId
        val channelOptOut = !accessControl.isMusicRemovalEnabledForChannel(request.ownerChannelId)
        val token = session.nextSessionToken()
        session.bindTrack(token, request.videoId, request.ownerChannelId)
        playback.refresh()
        try {
            val resolved = withContext(io) { itemResolver.resolve(request, channelOptOut) }
            withContext(playerDispatcher) {
                player.play(resolved.item, startMs = request.timestampSeconds * 1000L)
            }
            watchHistory.recordStart(resolved.streamItem, request.timestampSeconds)
            captions.clear()
            videoSession.onVideoResolved(request.videoId, resolved.streams, resolved.isOffline)
            segments.load(request.videoId)
            syncControls(isMini = false)
            controls.show()
        } catch (e: CancellationException) {
            throw e
        } catch (
            @Suppress(
                "TooGenericExceptionCaught",
            ) // Stream/extraction/decode errors must notify and close, not crash.
            e: Exception,) {
            failPlay(e)
        }
    }

    private fun saveWatchPosition(finishedOverride: Boolean = false) {
        watchHistory.savePosition(
            videoId = player.currentItem?.id,
            positionMs = player.positionMs,
            durationMs = player.durationMs,
            finishedOverride = finishedOverride,
        )
    }

    private fun failPlay(error: Throwable) {
        outside.notify(error.message ?: "Could not play video")
        close()
    }

    private fun onStreamLost() {
        outside.notify("Lost the connection to the video. Press play to try again.")
        syncControls()
    }

    private fun restartAudioOnly() = replay(player.positionMs, audioOnly = true)

    private fun replay(positionMs: Long, audioOnly: Boolean = player.currentItem?.video == null) {
        val current = player.currentItem ?: return
        play(
            PlayRequest(
                videoId = current.id,
                ownerChannelId = ownerChannelId,
                timestampSeconds = positionMs / 1_000L,
                keepQueue = true,
                audioOnly = audioOnly,
            ),
        )
    }

    private suspend fun restartCurrent(videoId: String, startMs: Long) {
        val channelOptOut = !accessControl.isMusicRemovalEnabledForChannel(ownerChannelId)
        runCatching {
            withContext(playerDispatcher) {
                player.playVideoId(videoId, channelOptOut = channelOptOut, startMs = startMs)
            }
        }
            .onFailure { outside.notify(it.message ?: "Could not change quality") }
    }

    private suspend fun onEnded(item: DesktopMediaItem) {
        saveWatchPosition(finishedOverride = true)
        if (!controlsHost.playsNext) {
            syncControls()
            return
        }
        val next = PlayingQueue.getNext()
        if (next == null || next == item.id) {
            syncControls()
            return
        }
        PlayingQueue.getStreams()
            .firstOrNull { it.url?.toID() == next }
            ?.let(PlayingQueue::updateCurrent)
        start(PlayRequest(next, keepQueue = true))
    }

    private companion object {
        const val DISPOSE_TIMEOUT_SECONDS = 1L
    }
}
