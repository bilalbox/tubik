package com.github.libretube.desktop.player

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.github.libretube.extensions.toID
import com.github.libretube.player.PlaybackSession
import com.github.libretube.player.PlaybackSessionState
import com.github.libretube.shared.ui.app.PlayRequest
import com.github.libretube.shared.ui.player.PlaybackController
import com.github.libretube.shared.ui.player.SpeedState
import com.github.libretube.util.PlayingQueue
import com.github.libretube.util.PlayingQueueMode
import com.github.libretube.util.normalizeChannelId
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import kotlin.coroutines.cancellation.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Callbacks notified by [DesktopPlaybackCoordinator] when playback state changes cross into the
 * overlay UI module.
 */
internal class DesktopCoordinatorCallbacks(
    val onOpening: () -> Unit = {},
    val onResolved: (PlayRequest, ResolvedDesktopItem) -> Unit = { _, _ -> },
    val onPlayFailed: (Throwable) -> Unit = {},
    val onControlsChanged: () -> Unit = {},
    val onStarted: () -> Unit = {},
    val onStreamLost: () -> Unit = {},
    val shouldPlayNext: () -> Boolean = { true },
)

/**
 * Coordinates desktop playback execution, threading, cancellation, stream resolution, watch
 * history, and [PlaybackSession] syncing behind one seam. Keeps Compose overlay state out so
 * lifecycle behavior is testable with an in-memory [DesktopPlaybackEngine].
 */
@Suppress(
    "TooManyFunctions",
    "LongParameterList",
) // Coordinator owns playback lifecycle, session sync, and switching in one cohesive module.
internal class DesktopPlaybackCoordinator(
    private val scope: CoroutineScope,
    val engine: DesktopPlaybackEngine,
    val session: PlaybackSession,
    private val itemResolver: DesktopItemResolver,
    private val watchHistory: DesktopWatchHistory,
    private val preferences: DesktopPlaybackSettings,
    private val io: CoroutineDispatcher = Dispatchers.IO,
    private val callbacks: DesktopCoordinatorCallbacks = DesktopCoordinatorCallbacks(),
) : PlaybackController {
    private val playerExecutor = Executors.newSingleThreadExecutor { runnable ->
        Thread(runnable, "tubik-player-cmd").apply { isDaemon = true }
    }
    private val playerDispatcher = playerExecutor.asCoroutineDispatcher()
    private var playJob: Job? = null
    private var seekJob: Job? = null
    private var ownerChannelId: String? = null

    /**
     * The item whose position may be saved. Null while the engine switches items: it then shows the
     * new item with the old one's position for a moment, which would be saved for the wrong video.
     */
    private var settledItemId: String? = null

    override var speed by mutableStateOf(session.state.value.toSpeedState())
        private set

    override var skipsSilence by mutableStateOf(false)
        private set

    init {
        scope.launch {
            session.state.collect(::applySession)
        }
        // A crash or a forced quit then loses at most one interval.
        scope.launch {
            while (isActive) {
                delay(SAVE_INTERVAL_MS)
                if (engine.isPlaying) saveWatchPosition()
            }
        }
    }

    private fun applySession(state: PlaybackSessionState) {
        speed = state.toSpeedState()
        engine.chooseSpeed(state.effectiveSpeed)
        engine.enableMusicRemoval(state.isMusicRemovalEnabled)
    }

    override fun choosePreferredSpeed(speed: Float) {
        val effective = session.setPreferredSpeed(speed)
        engine.chooseSpeed(effective)
        this.speed = session.state.value.toSpeedState()
    }

    override fun skipSilence(skip: Boolean) {
        skipsSilence = skip
    }

    override fun seekTo(positionMillis: Long) = seekAsync(positionMillis)

    override fun play(videoId: String) = playQueued(videoId)

    fun play(request: PlayRequest) {
        val audioOnly = preferences.startsAudioOnly(request.audioOnly, request.ownerChannelId)
        launchPlay(request.copy(audioOnly = audioOnly), isReplay = false)
    }

    /** Plays [videoId] from the current queue, keeping the queue's channel and offline mode. */
    fun playQueued(videoId: String) {
        val queued = PlayingQueue.getStreams().firstOrNull { it.url?.toID() == videoId }
        play(
            PlayRequest(
                videoId = videoId,
                ownerChannelId = queued?.uploaderUrl,
                keepQueue = true,
                preferOffline = PlayingQueue.queueMode == PlayingQueueMode.OFFLINE,
            ),
        )
    }

    fun playNext() {
        PlayingQueue.getNext()?.let(::playQueued)
    }

    fun playPrevious() {
        PlayingQueue.getPrev()?.let(::playQueued)
    }

    private fun launchPlay(request: PlayRequest, isReplay: Boolean) {
        playJob?.cancel()
        // A seek meant for the video on screen must not land on the one about to start.
        seekJob?.cancel()
        playJob = scope.launch { start(request, isReplay) }
    }

    /**
     * Seeks when no load is in flight; while another video loads, the controls still show the old
     * one, so a seek from them is dropped.
     */
    fun seekAsync(positionMs: Long) {
        val itemId = engine.currentItem?.id ?: return
        if (playJob?.isActive == true || engine.streamFailed) return
        seekJob?.cancel()
        seekJob = scope.launch {
            try {
                withContext(playerDispatcher) {
                    if (engine.currentItem?.id == itemId) engine.seekTo(positionMs)
                }
                callbacks.onControlsChanged()
            } catch (e: CancellationException) {
                throw e
            } catch (
                @Suppress(
                    "TooGenericExceptionCaught",
                ) // A failed seek leaves no usable playback; notify and close, not crash.
                e: Exception,) {
                callbacks.onPlayFailed(e)
            }
        }
    }

    /** Resumes normally, or invalidates and replays from the current position after stream loss. */
    fun resumeOrReplay() {
        if (engine.streamFailed) {
            replay(engine.positionMs)
        } else {
            engine.resume()
        }
    }

    fun replay(positionMs: Long, audioOnly: Boolean = engine.currentItem?.isAudioOnly == true) {
        val current = engine.currentItem ?: return
        if (engine.streamFailed) {
            itemResolver.invalidate(current.id)
        }
        launchPlay(
            PlayRequest(
                videoId = current.id,
                ownerChannelId = ownerChannelId,
                timestampSeconds = positionMs / MS_PER_SECOND,
                keepQueue = true,
                audioOnly = audioOnly,
                preferOffline = PlayingQueue.queueMode == PlayingQueueMode.OFFLINE,
            ),
            isReplay = true,
        )
    }

    fun switchQuality(height: Int) {
        val item = engine.currentItem ?: return
        itemResolver.chooseHeight(item.id, height)
        replay(engine.positionMs, audioOnly = item.isAudioOnly)
    }

    fun switchAudioTrack(trackId: String?) {
        val item = engine.currentItem ?: return
        itemResolver.chooseAudioTrack(item.id, trackId)
        replay(engine.positionMs, audioOnly = item.isAudioOnly)
    }

    fun stopAndSave() {
        saveWatchPosition()
        settledItemId = null
        playJob?.cancel()
        seekJob?.cancel()
        scope.launch(playerDispatcher) { engine.stop() }
    }

    fun onItemEnded(item: DesktopMediaItem) {
        saveWatchPosition(finishedOverride = true)
        val repeatsItem = PlayingQueue.repeatMode == PlayingQueue.REPEAT_MODE_ONE
        val next = if (callbacks.shouldPlayNext()) PlayingQueue.getNext() else null
        when {
            // Repeating the whole queue comes back to the same video when it is the only one.
            repeatsItem || next == item.id -> replay(positionMs = 0L)
            next == null -> callbacks.onControlsChanged()
            else -> playQueued(next)
        }
    }

    fun onStreamLost() {
        callbacks.onStreamLost()
    }

    fun saveWatchPosition(finishedOverride: Boolean = false) {
        settledPosition(finishedOverride)?.let(watchHistory::savePosition)
    }

    private fun settledPosition(finishedOverride: Boolean = false): DesktopWatchPosition? {
        val item = engine.currentItem?.takeIf { it.id == settledItemId } ?: return null
        return DesktopWatchPosition(
            videoId = item.id,
            positionMs = engine.positionMs,
            durationMs = engine.durationMs,
            audioOnly = item.isAudioOnly,
            finishedOverride = finishedOverride,
        )
    }

    fun dispose() {
        // [scope] is ending with the window, so this save can't be left to it.
        settledPosition()?.let(watchHistory::savePositionBlocking)
        settledItemId = null
        playJob?.cancel()
        seekJob?.cancel()
        playerDispatcher.close()
        playerExecutor.shutdown()
        playerExecutor.awaitTermination(DISPOSE_TIMEOUT_SECONDS, TimeUnit.SECONDS)
        engine.close()
    }

    private suspend fun start(request: PlayRequest, isReplay: Boolean) {
        saveWatchPosition()
        if (!request.keepQueue) PlayingQueue.clear()
        PlayingQueue.queueMode =
            if (request.preferOffline) PlayingQueueMode.OFFLINE else PlayingQueueMode.ONLINE
        callbacks.onOpening()
        try {
            val resolved = withContext(io) { itemResolver.resolve(request) }
            val requestedMs = request.timestampSeconds * MS_PER_SECOND
            val startMs =
                if (isReplay || requestedMs > 0L) requestedMs
                else watchHistory.resumePositionMs(resolved.streamItem, resolved.item.isAudioOnly)
            currentCoroutineContext().ensureActive()
            PlayingQueue.updateCurrent(resolved.streamItem)
            callbacks.onResolved(request, resolved)
            settledItemId = null
            if (!isReplay) bindTrack(request, resolved)
            val startPaused = !isReplay && !preferences.startsPlaying(resolved.item.isAudioOnly)
            withContext(playerDispatcher) { engine.play(resolved.item, startMs, startPaused) }
            settledItemId = resolved.item.id
            watchHistory.recordStart(resolved.streamItem, startMs, resolved.item.isAudioOnly)
            callbacks.onStarted()
        } catch (e: CancellationException) {
            throw e
        } catch (
            @Suppress(
                "TooGenericExceptionCaught",
            ) // Stream/extraction/decode errors must notify and close, not crash.
            e: Exception,) {
            callbacks.onPlayFailed(e)
        }
    }

    /**
     * Applies the channel's Channel Opt-Out and the category's speed. The channel is only certain
     * once the video is resolved, and until then the previous video is still heard, so that one is
     * paused first: its audio must not pass through under the next channel's Channel Opt-Out.
     */
    private fun bindTrack(request: PlayRequest, resolved: ResolvedDesktopItem) {
        ownerChannelId = normalizeChannelId(resolved.streamItem.uploaderUrl, request.ownerChannelId)
        if (engine.isPlaying) engine.pause()
        session.bindTrack(
            sessionToken = session.nextSessionToken(),
            videoId = request.videoId,
            channelId = ownerChannelId,
            category = resolved.streams?.category,
        )
        // Not left to the collector: the engine must know about Music Removal before it starts.
        applySession(session.state.value)
    }

    private companion object {
        const val MS_PER_SECOND = 1_000L
        const val DISPOSE_TIMEOUT_SECONDS = 1L
        const val SAVE_INTERVAL_MS = 15_000L
    }
}

internal fun PlaybackSessionState.toSpeedState() = SpeedState(effectiveSpeed, isMusicRemovalEnabled)
