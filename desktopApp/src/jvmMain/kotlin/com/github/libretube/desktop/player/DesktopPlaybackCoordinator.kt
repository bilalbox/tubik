package com.github.libretube.desktop.player

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.github.libretube.api.obj.StreamItem
import com.github.libretube.extensions.toID
import com.github.libretube.player.PlaybackSession
import com.github.libretube.player.PlaybackSessionState
import com.github.libretube.shared.ui.app.PlayRequest
import com.github.libretube.shared.ui.player.PlaybackController
import com.github.libretube.shared.ui.player.SpeedState
import com.github.libretube.util.PlayingQueue
import com.github.libretube.util.PlayingQueueMode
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

    override var speed by mutableStateOf(session.state.value.toSpeedState())
        private set

    override var skipsSilence by mutableStateOf(false)
        private set

    init {
        scope.launch {
            session.state.collect { state ->
                speed = state.toSpeedState()
                engine.chooseSpeed(state.effectiveSpeed)
                engine.enableMusicRemoval(state.isMusicRemovalEnabled)
            }
        }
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

    override fun play(videoId: String) = play(PlayRequest(videoId, keepQueue = true))

    fun play(request: PlayRequest) {
        playJob?.cancel()
        // A seek meant for the video on screen must not land on the one about to start.
        seekJob?.cancel()
        playJob = scope.launch { start(request) }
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
            withContext(playerDispatcher) {
                if (engine.currentItem?.id == itemId) engine.seekTo(positionMs)
            }
            callbacks.onControlsChanged()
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

    fun replay(positionMs: Long, audioOnly: Boolean = engine.currentItem?.video == null) {
        val current = engine.currentItem ?: return
        if (engine.streamFailed) {
            itemResolver.invalidate(current.id)
        }
        play(
            PlayRequest(
                videoId = current.id,
                ownerChannelId = ownerChannelId,
                timestampSeconds = positionMs / MS_PER_SECOND,
                keepQueue = true,
                audioOnly = audioOnly,
            ),
        )
    }

    fun switchQuality(height: Int) {
        itemResolver.setMaxHeight(height)
        val item = engine.currentItem ?: return
        replay(engine.positionMs, audioOnly = item.isAudioOnly)
    }

    fun switchAudioTrack(trackId: String?) {
        val item = engine.currentItem ?: return
        itemResolver.chooseAudioTrack(item.id, trackId)
        replay(engine.positionMs, audioOnly = item.isAudioOnly)
    }

    fun stopAndSave() {
        saveWatchPosition()
        playJob?.cancel()
        seekJob?.cancel()
        scope.launch(playerDispatcher) { engine.stop() }
    }

    fun onItemEnded(item: DesktopMediaItem) {
        saveWatchPosition(finishedOverride = true)
        val next = if (callbacks.shouldPlayNext()) PlayingQueue.getNext() else null
        if (next == null || next == item.id) {
            callbacks.onControlsChanged()
            return
        }
        PlayingQueue.getStreams()
            .firstOrNull { it.url?.toID() == next }
            ?.let(PlayingQueue::updateCurrent)
        play(PlayRequest(next, keepQueue = true))
    }

    fun onStreamLost() {
        callbacks.onStreamLost()
    }

    fun saveWatchPosition(finishedOverride: Boolean = false) {
        watchHistory.savePosition(
            videoId = engine.currentItem?.id,
            positionMs = engine.positionMs,
            durationMs = engine.durationMs,
            finishedOverride = finishedOverride,
        )
    }

    fun dispose() {
        playJob?.cancel()
        seekJob?.cancel()
        playerDispatcher.close()
        playerExecutor.shutdown()
        playerExecutor.awaitTermination(DISPOSE_TIMEOUT_SECONDS, TimeUnit.SECONDS)
        engine.close()
    }

    private suspend fun start(request: PlayRequest) {
        saveWatchPosition()
        if (!request.keepQueue) PlayingQueue.clear()
        callbacks.onOpening()
        ownerChannelId = request.ownerChannelId
        val token = session.nextSessionToken()
        session.bindTrack(token, request.videoId, request.ownerChannelId)
        try {
            val resolved = withContext(io) { itemResolver.resolve(request) }
            currentCoroutineContext().ensureActive()
            applyQueueUpdate(request, resolved)
            callbacks.onResolved(request, resolved)
            withContext(playerDispatcher) {
                engine.play(resolved.item, startMs = request.timestampSeconds * MS_PER_SECOND)
            }
            watchHistory.recordStart(resolved.streamItem, request.timestampSeconds)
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

    private fun applyQueueUpdate(request: PlayRequest, resolved: ResolvedDesktopItem) {
        if (resolved.isOffline) {
            if (resolved.setOfflineQueueMode) PlayingQueue.queueMode = PlayingQueueMode.OFFLINE
            PlayingQueue.updateCurrent(resolved.streamItem)
        } else {
            PlayingQueue.queueMode = PlayingQueueMode.ONLINE
            PlayingQueue.updateCurrent(
                StreamItem(
                    url = request.videoId,
                    title = resolved.streams?.title ?: resolved.streamItem.title,
                    uploaderUrl = request.ownerChannelId,
                    duration = resolved.streams?.duration ?: resolved.streamItem.duration,
                ),
            )
        }
    }

    private companion object {
        const val MS_PER_SECOND = 1_000L
        const val DISPOSE_TIMEOUT_SECONDS = 1L
    }
}

internal fun PlaybackSessionState.toSpeedState() = SpeedState(effectiveSpeed, isMusicRemovalEnabled)
