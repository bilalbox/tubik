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
import com.github.libretube.extensions.toID
import com.github.libretube.player.PlaybackSession
import com.github.libretube.player.PlaybackStreamResolver
import com.github.libretube.repo.RoomWatchStateStore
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
import java.io.IOException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Desktop video player slot: owns [DesktopPlayer], shared controllers, and the [PlayerFrame] UI
 * (full + mini). Screen Pin stays [ScreenPinState.HIDDEN]; PiP window work is step 8.
 */
@Suppress("TooManyFunctions") // Layer surface mirrors Android VideoPlayerLayer.
class DesktopPlayerLayer(
    private val scope: CoroutineScope,
    settings: SettingsStore,
    private val outside: Outside,
    private val images: MediaImages?,
    private val accessControl: AccessControl = AccessControl.instance,
    private val io: CoroutineDispatcher = Dispatchers.IO,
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
            resolver = resolver,
            onItemEnded = { item -> scope.launch { onEnded(item) } },
        )

    val playback =
        DesktopPlaybackController(scope, player, session) { id ->
            play(PlayRequest(id, keepQueue = true))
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

    var sheet by mutableStateOf<PlayerSheet?>(null)

    var showsTimeLeft by mutableStateOf(false)
        private set

    private var ownerChannelId: String? = null

    val controlsHost =
        DesktopVideoControlsHost(
            player = player,
            onClose = ::close,
            onPlayPrevious = {
                PlayingQueue.getPrev()?.let { play(PlayRequest(it, keepQueue = true)) }
            },
            onPlayNext = {
                PlayingQueue.getNext()?.let { play(PlayRequest(it, keepQueue = true)) }
            },
            onToggleFullscreen = { isFullscreen = !isFullscreen },
            onToggleTimeLeft = ::toggleTimeLeft,
            onOpenSheet = { sheet = it },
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
                addQueueToPlaylist = { outside.notify("Playlists from the queue arrive later") },
            )

    val fills: Boolean
        get() = isOpen && isFullscreen

    fun play(request: PlayRequest) {
        if (request.audioOnly) {
            outside.notify("Audio-only playback arrives in a later build")
            return
        }
        scope.launch { start(request) }
    }

    fun close() {
        isOpen = false
        isFullscreen = false
        sheet = null
        options.clear()
        timer.stop()
        player.stop()
        controls.enable(false)
        position.place(mini = true)
        syncControls(isMini = true)
    }

    fun dispose() {
        timer.stop()
        player.close()
        queue.close()
    }

    fun toggleTimeLeft() {
        showsTimeLeft = !showsTimeLeft
        syncControls()
    }

    @Composable
    @NonRestartableComposable
    fun Content(bottom: Dp) {
        DesktopPlayerContent(this, bottom)
    }

    fun syncControls(isMini: Boolean = position.isMini) {
        val item = player.currentItem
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
                isInPictureInPicture = false,
                showsTimeLeft = showsTimeLeft,
            )
        }
        controls.enable(isOpen && !isMini)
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
        val resolved = resolver.resolve(request.videoId)
        resolver.onVideoStarted(request.videoId)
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
        PlayingQueue.updateCurrent(
            StreamItem(
                url = request.videoId,
                title = resolved.streams.title,
                uploaderUrl = request.ownerChannelId,
                duration = resolved.streams.duration,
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
