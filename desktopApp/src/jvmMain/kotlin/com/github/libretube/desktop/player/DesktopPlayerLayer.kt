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
import com.github.libretube.shared.ui.browse.MediaImages
import com.github.libretube.shared.ui.controls.ScreenPinState
import com.github.libretube.shared.ui.controls.VideoControlsController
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
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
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
    accessControl: AccessControl = AccessControl.instance,
    private val io: CoroutineDispatcher = Dispatchers.IO,
    findDownload: suspend (String) -> DownloadWithItems? = { videoId ->
        DomainRuntime.database().downloadDao().findById(videoId)
    },
    hooks: DesktopPlayerHooks = DesktopPlayerHooks(),
    userData: () -> UserDataRepository = { UserDataRepository.instance },
) {
    private val watchHistory = DesktopWatchHistory(scope, settings, io, userData)
    private val playerExecutor = Executors.newSingleThreadExecutor { runnable ->
        Thread(runnable, "tubik-player-cmd").apply { isDaemon = true }
    }
    private val playerDispatcher = playerExecutor.asCoroutineDispatcher()
    private var playJob: Job? = null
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
        DesktopPlaybackController(scope, player, session, onSeek = ::seekAsync) { id ->
            play(PlayRequest(id, keepQueue = true))
        }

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
            onPlayAudioOnly = { replay(player.positionMs, audioOnly = true) },
        )

    val segments =
        DesktopSponsorBlock(
            scope = scope,
            seekTo = ::seekAsync,
            io = io,
            onSegmentsLoaded = { loaded -> videoSession.onSegmentsLoaded(loaded) },
        )

    val options =
        DesktopVideoOptions(
            outside,
            onQualitySelected = { height ->
                player.setMaxHeight(height)
                player.currentItem?.id?.let { id ->
                    scope.launch {
                        restartCurrent(id, player.positionMs, "Could not change quality")
                    }
                }
            },
            onCaptionSelected = captions::select,
            onAudioSelected = ::switchAudioTrack,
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
        playJob?.cancel()
        // a seek meant for the video on screen must not land on the one about to start
        seekJob?.cancel()
        playJob = scope.launch { start(request) }
    }

    /**
     * Seeks; after a lost stream, plays the video again from [positionMs] instead. While another
     * video loads, the controls still show the old one, so a seek from them is dropped: it would
     * otherwise land on the new video, measured against the old video's length.
     */
    fun seekAsync(positionMs: Long) {
        val itemId = player.currentItem?.id
        when {
            player.streamFailed -> replay(positionMs)
            itemId != null && playJob?.isActive != true -> seekCurrent(itemId, positionMs)
        }
    }

    private fun seekCurrent(itemId: String, positionMs: Long) {
        seekJob?.cancel()
        seekJob = scope.launch {
            withContext(playerDispatcher) {
                if (player.currentItem?.id == itemId) player.seekTo(positionMs)
            }
            syncControls()
        }
    }

    fun close() {
        saveWatchPosition()
        playJob?.cancel()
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
        playJob?.cancel()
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
        captions.sync(player.positionMs)
        segments.sync(player.positionMs)
        controls.update { controlsState(isMini) }
        controls.enable(isOpen && !isMini && !isPictureInPicture)
    }

    private val itemResolver =
        DesktopItemResolver(
            resolver,
            options,
            { player.maxHeight },
            findDownload,
            isChannelAllowed = { accessControl.snapshot().isChannelAllowed(it) },
            audioTrackFor = player.audioTrack::idFor,
        )

    private suspend fun start(request: PlayRequest) {
        saveWatchPosition()
        if (!request.keepQueue) PlayingQueue.clear()
        isOpen = true
        position.maximize()
        controls.enable(true)
        ownerChannelId = request.ownerChannelId
        val token = session.nextSessionToken()
        session.bindTrack(token, request.videoId, request.ownerChannelId)
        playback.refresh()
        try {
            val resolved = withContext(io) { itemResolver.resolve(request, channelOptOut = false) }
            currentCoroutineContext().ensureActive()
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

    private fun replay(positionMs: Long, audioOnly: Boolean = player.currentItem?.video == null) {
        val current = player.currentItem ?: return
        if (player.streamFailed) {
            resolver.invalidate(current.id)
        }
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

    private suspend fun restartCurrent(videoId: String, startMs: Long, failure: String) {
        runCatching {
            withContext(playerDispatcher) {
                player.playVideoId(videoId, channelOptOut = false, startMs = startMs)
            }
        }
            .onFailure { outside.notify(it.message ?: failure) }
    }

    /** Plays [trackId] (null: the original track) from the current position. */
    private fun switchAudioTrack(trackId: String?) {
        val item = player.currentItem ?: return
        player.audioTrack.choose(item.id, trackId)
        val positionMs = player.positionMs
        val progressiveVideo = item.video != null && item.sabr == null && item.hls == null
        if (progressiveVideo) {
            scope.launch { restartCurrent(item.id, positionMs, "Could not change audio track") }
        } else {
            replay(positionMs, audioOnly = item.isAudioOnly)
        }
    }

    private fun onEnded(item: DesktopMediaItem) {
        saveWatchPosition(finishedOverride = true)
        val next = if (controlsHost.playsNext) PlayingQueue.getNext() else null
        if (next == null || next == item.id) {
            syncControls()
            return
        }
        PlayingQueue.getStreams()
            .firstOrNull { it.url?.toID() == next }
            ?.let(PlayingQueue::updateCurrent)
        play(PlayRequest(next, keepQueue = true))
    }

    private companion object {
        const val DISPOSE_TIMEOUT_SECONDS = 1L
    }
}
