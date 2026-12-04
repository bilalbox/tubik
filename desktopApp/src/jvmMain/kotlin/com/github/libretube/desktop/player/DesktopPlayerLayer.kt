package com.github.libretube.desktop.player

import androidx.compose.runtime.Composable
import androidx.compose.runtime.NonRestartableComposable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.unit.Dp
import com.github.libretube.api.obj.StreamItem
import com.github.libretube.constants.PreferenceKeys
import com.github.libretube.data.settings.SettingsStore
import com.github.libretube.db.obj.DownloadWithItems
import com.github.libretube.domain.DomainRuntime
import com.github.libretube.extensions.toID
import com.github.libretube.player.PlaybackSession
import com.github.libretube.player.PlaybackStreamResolver
import com.github.libretube.player.ResolvedPlaybackStream
import com.github.libretube.repo.RoomWatchStateStore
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
import com.github.libretube.shared.ui.player.PlayerSheet
import com.github.libretube.shared.ui.player.PlayerSheetHost
import com.github.libretube.shared.ui.player.QueueController
import com.github.libretube.util.AccessControl
import com.github.libretube.util.PlayingQueue
import com.github.libretube.util.PlayingQueueMode
import java.io.IOException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Desktop video player slot: owns [DesktopPlayer], shared controllers, and the [PlayerFrame] UI
 * (full + mini). Screen Pin stays [ScreenPinState.HIDDEN]; PiP is an always-on-top companion
 * window.
 */
@Suppress("TooManyFunctions") // Layer surface mirrors Android VideoPlayerLayer.
class DesktopPlayerLayer(
    private val scope: CoroutineScope,
    settings: SettingsStore,
    private val outside: Outside,
    private val images: MediaImages?,
    private val addQueueToPlaylist: () -> Unit = {
        outside.notify("Playlists aren't available here")
    },
    private val accessControl: AccessControl = AccessControl.instance,
    private val io: CoroutineDispatcher = Dispatchers.IO,
    private val findDownload: suspend (String) -> DownloadWithItems? = { videoId ->
        DomainRuntime.database().downloadDao().findById(videoId)
    },
) {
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
            engineFactory = { runCatching { createDesktopMusicRemovalEngine() }.getOrNull() },
            output = createDesktopPcmSink(),
            resolver = resolver,
            onItemEnded = { item -> scope.launch { onEnded(item) } },
        )

    val playback =
        DesktopPlaybackController(scope, player, session) { id ->
            play(PlayRequest(id, keepQueue = true))
        }

    val captions = DesktopCaptions(scope)
    val segments = DesktopSponsorBlock(scope, seekTo = player::seekTo)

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

    var isPictureInPicture by mutableStateOf(false)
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
        )

    val frameHost =
        object : PlayerFrameHost {
            override fun onMoved(progress: Float) = Unit

            override fun onSettled(isMini: Boolean) {
                syncControls(isMini = isMini)
            }

            override fun onClosed() = close()
        }

    val sheetHost: PlayerSheetHost
        get() =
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

    fun close() {
        isOpen = false
        isFullscreen = false
        isPictureInPicture = false
        sheet = null
        options.clear()
        captions.clear()
        segments.clear()
        timer.stop()
        player.stop()
        controls.enable(false)
        position.place(mini = true)
        syncControls(isMini = true)
    }

    fun dispose() {
        timer.stop()
        captions.clear()
        segments.clear()
        player.close()
        queue.close()
    }

    fun toggleTimeLeft() {
        showsTimeLeft = !showsTimeLeft
        syncControls()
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
                    applyShortcut(shortcut)
                    true
                }
            }
        if (handled) syncControls()
        return handled
    }

    private fun applyShortcut(shortcut: PlayerShortcut) {
        when (shortcut) {
            PlayerShortcut.TogglePlay -> controlsHost.run(VideoAction.TOGGLE_PLAYING)
            PlayerShortcut.SeekBack ->
                player.seekTo(player.positionMs - DesktopVideoControlsHost.DEFAULT_SEEK_MS)
            PlayerShortcut.SeekForward ->
                player.seekTo(player.positionMs + DesktopVideoControlsHost.DEFAULT_SEEK_MS)
            PlayerShortcut.VolumeUp ->
                player.setVolume(player.volume + DesktopPlayerShortcuts.VolumeStep)
            PlayerShortcut.VolumeDown ->
                player.setVolume(player.volume - DesktopPlayerShortcuts.VolumeStep)
            PlayerShortcut.ToggleFullscreen -> toggleFullscreen()
            PlayerShortcut.ToggleMute -> player.toggleUserMute()
            PlayerShortcut.TogglePictureInPicture -> togglePictureInPicture()
            PlayerShortcut.SpeedUp -> bumpSpeed(up = true)
            PlayerShortcut.SpeedDown -> bumpSpeed(up = false)
            PlayerShortcut.ExitOverlay -> Unit
        }
    }

    private fun bumpSpeed(up: Boolean) {
        val state = session.state.value
        val next =
            DesktopPlayerShortcuts.steppedSpeed(
                state.preferredSpeed,
                up = up,
                removesMusic = state.isMusicRemovalEnabled,
            )
        playback.choosePreferredSpeed(next)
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
                isFullscreen = isFullscreen,
                isLoading = isOpen && item == null,
                isMini = isMini,
                isInPictureInPicture = isPictureInPicture,
                showsTimeLeft = showsTimeLeft,
                canSkipSegment = segments.canSkip,
                sponsorBlock = segments.skipEnabled,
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

    private suspend fun start(request: PlayRequest) {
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
            val item = withContext(io) { resolveItem(request, channelOptOut) }
            player.play(item, startMs = request.timestampSeconds * 1000L)
            captions.clear()
            segments.load(request.videoId)
            syncControls(isMini = false)
        } catch (e: IllegalStateException) {
            failPlay(e)
        } catch (e: IOException) {
            failPlay(e)
        }
    }

    private fun failPlay(error: Throwable) {
        outside.notify(error.message ?: "Could not play video")
        close()
    }

    private suspend fun resolveItem(
        request: PlayRequest,
        channelOptOut: Boolean,
    ): DesktopMediaItem {
        val useOffline = request.preferOffline || PlayingQueue.queueMode == PlayingQueueMode.OFFLINE
        return if (useOffline) {
            resolveOffline(request, channelOptOut)
        } else {
            resolveOnline(request, channelOptOut)
        }
    }

    private suspend fun resolveOffline(
        request: PlayRequest,
        channelOptOut: Boolean,
    ): DesktopMediaItem {
        PlayingQueue.queueMode = PlayingQueueMode.OFFLINE
        val entry =
            findDownload(request.videoId)
                ?: error("${DesktopOfflineMedia.NOT_FOUND_MESSAGE} for ${request.videoId}")
        // PreferOffline never falls back to network when files are incomplete/missing.
        val item =
            DesktopOfflineMedia.mediaItem(
                entry,
                channelOptOut = channelOptOut,
                audioOnly = request.audioOnly,
            )
        options.clear()
        PlayingQueue.updateCurrent(entry.download.toStreamItem())
        return item
    }

    private suspend fun resolveOnline(
        request: PlayRequest,
        channelOptOut: Boolean,
    ): DesktopMediaItem {
        PlayingQueue.queueMode = PlayingQueueMode.ONLINE
        val resolved = resolver.resolve(request.videoId)
        resolver.onVideoStarted(request.videoId)
        PlayingQueue.updateCurrent(
            StreamItem(
                url = request.videoId,
                title = resolved.streams.title,
                uploaderUrl = request.ownerChannelId,
                duration = resolved.streams.duration,
            ),
        )
        if (request.audioOnly) {
            return resolveOnlineAudioOnly(request, resolved, channelOptOut)
        }
        val adaptive =
            DesktopStreamSelector.choose(resolved, player.maxHeight)
                ?: error("no progressive streams for ${request.videoId}")
        options.bindResolved(
            DesktopResolvedChoices(
                videoId = request.videoId,
                videos = resolved.streams.videoStreams,
                audios = resolved.streams.audioStreams,
                captions = adaptive.captions,
                selectedVideo = adaptive.video,
                selectedAudio = adaptive.audio,
            ),
        )
        val videoUrl =
            adaptive.video.url?.takeIf { it.isNotBlank() }
                ?: error("video url missing for ${request.videoId}")
        val audioUrl =
            adaptive.audio.url?.takeIf { it.isNotBlank() }
                ?: error("audio url missing for ${request.videoId}")
        return DesktopMediaItem(
            id = request.videoId,
            title = resolved.streams.title,
            video = StreamEndpoint(videoUrl, resolved.transportContext.resolveUserAgent(videoUrl)),
            audio = StreamEndpoint(audioUrl, resolved.transportContext.resolveUserAgent(audioUrl)),
            channelOptOut = channelOptOut,
            durationMs = resolved.streams.duration * 1_000L,
            captions = adaptive.captions,
        )
    }

    private fun resolveOnlineAudioOnly(
        request: PlayRequest,
        resolved: ResolvedPlaybackStream,
        channelOptOut: Boolean,
    ): DesktopMediaItem {
        val audioStream =
            DesktopStreamSelector.chooseAudio(resolved)
                ?: error("no progressive audio for ${request.videoId}")
        options.bindResolved(
            DesktopResolvedChoices(
                videoId = request.videoId,
                videos = emptyList(),
                audios = resolved.streams.audioStreams,
                captions = resolved.streams.subtitles,
                selectedVideo = null,
                selectedAudio = audioStream,
            ),
        )
        val audioUrl =
            audioStream.url?.takeIf { it.isNotBlank() }
                ?: error("audio url missing for ${request.videoId}")
        return DesktopMediaItem(
            id = request.videoId,
            title = resolved.streams.title,
            audio = StreamEndpoint(audioUrl, resolved.transportContext.resolveUserAgent(audioUrl)),
            channelOptOut = channelOptOut,
            durationMs = resolved.streams.duration * 1_000L,
            captions = resolved.streams.subtitles,
        )
    }

    private suspend fun restartCurrent(videoId: String, startMs: Long) {
        val channelOptOut = !accessControl.isMusicRemovalEnabledForChannel(ownerChannelId)
        runCatching {
            player.playVideoId(videoId, channelOptOut = channelOptOut, startMs = startMs)
        }
            .onFailure { outside.notify(it.message ?: "Could not change quality") }
    }

    private suspend fun onEnded(item: DesktopMediaItem) {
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
}
