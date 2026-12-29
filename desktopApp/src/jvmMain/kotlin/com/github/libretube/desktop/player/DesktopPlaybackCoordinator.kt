package com.github.libretube.desktop.player

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.github.libretube.api.obj.StreamItem
import com.github.libretube.domain.AfterVideo
import com.github.libretube.domain.PlaybackPosition
import com.github.libretube.domain.PlaybackQueue
import com.github.libretube.domain.QueueSource
import com.github.libretube.domain.WatchProgress
import com.github.libretube.extensions.toID
import com.github.libretube.player.PlaybackSession
import com.github.libretube.player.PlaybackSessionState
import com.github.libretube.player.RecoveryStep
import com.github.libretube.player.StreamRecovery
import com.github.libretube.shared.ui.app.PlayRequest
import com.github.libretube.shared.ui.player.PlaybackController
import com.github.libretube.shared.ui.player.SpeedState
import com.github.libretube.util.normalizeChannelId
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import kotlin.coroutines.cancellation.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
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
    val isVideoVisible: () -> Boolean = { true },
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
    private val watchProgress: WatchProgress,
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
    private var related: List<StreamItem> = emptyList()
    private val queue = PlaybackQueue.instance
    private val recovery = itemResolver.recovery

    /** What to open again after a loss. The engine may have nothing left of it. */
    private var lost: PlayRequest? = null

    /** Whether nothing happens until the user tries again. */
    val waitsForRetry: Boolean
        get() = lost != null && recovery.hasGivenUp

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
        scope.launch { watchProgress.keepSaving { settledPosition().takeIf { engine.isPlaying } } }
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
        launchPlay(request.copy(audioOnly = audioOnly), StartReason.NEW)
    }

    /** Plays [videoId] from the current queue, keeping the queue's channel and offline mode. */
    fun playQueued(videoId: String) {
        val queued = queue.streams.firstOrNull { it.url?.toID() == videoId }
        play(
            PlayRequest(
                videoId = videoId,
                ownerChannelId = queued?.uploaderUrl,
                keepQueue = true,
                preferOffline = queue.isOffline,
            ),
        )
    }

    fun playNext() {
        queue.nextId?.let(::playQueued)
    }

    fun playPrevious() {
        queue.previousId?.let(::playQueued)
    }

    /** The countdown is over, or nobody can see it anymore. */
    fun endCountdown() {
        queue.endCountdown()?.let(::playQueued)
    }

    private fun launchPlay(
        request: PlayRequest,
        reason: StartReason,
        startPaused: Boolean = false,
    ) {
        queue.cancelCountdown()
        // A seek meant for the video on screen must not land on the one about to start.
        seekJob?.cancel()
        lost = request.takeIf { reason == StartReason.RECOVERY }
        // Known before the previous one ends, so that whoever waits for that sees this one.
        val previous = playJob
        val next = scope.launch(start = CoroutineStart.LAZY) { start(request, reason, startPaused) }
        playJob = next
        previous?.cancel()
        next.start()
    }

    /**
     * Seeks when no load is in flight; while another video loads, the controls still show the old
     * one, so a seek from them is dropped.
     */
    fun seekAsync(positionMs: Long) {
        val itemId = engine.currentItem?.id ?: return
        if (playJob?.isActive == true || engine.streamFailed) return
        queue.cancelCountdown()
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

    /** Resumes normally, or opens the video again at the same time if its stream was lost. */
    fun resumeOrReplay() {
        queue.cancelCountdown()
        val request = lost ?: requestAt(engine.positionMs).takeIf { engine.streamFailed }
        if (request == null) return engine.resume()
        recovery.onReopenedByUser()
        reopen(request)
    }

    fun replay(positionMs: Long, audioOnly: Boolean = engine.currentItem?.isAudioOnly == true) {
        val request = requestAt(positionMs, audioOnly) ?: return
        if (engine.streamFailed) {
            recovery.onReopenedByUser()
            reopen(request)
        } else {
            launchPlay(request, StartReason.REPLAY)
        }
    }

    private fun reopen(request: PlayRequest, startPaused: Boolean = false) {
        itemResolver.invalidate(request.videoId)
        launchPlay(request, StartReason.RECOVERY, startPaused)
    }

    private fun requestAt(
        positionMs: Long,
        audioOnly: Boolean = engine.currentItem?.isAudioOnly == true,
    ): PlayRequest? =
        engine.currentItem?.let {
            PlayRequest(
                videoId = it.id,
                ownerChannelId = ownerChannelId,
                timestampSeconds = positionMs / MS_PER_SECOND,
                keepQueue = true,
                audioOnly = audioOnly,
                preferOffline = queue.isOffline,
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
        queue.cancelCountdown()
        saveWatchPosition()
        settledItemId = null
        lost = null
        playJob?.cancel()
        seekJob?.cancel()
        scope.launch(playerDispatcher) { engine.stop() }
    }

    fun onItemEnded(item: DesktopMediaItem) {
        saveWatchPosition(hasEnded = true)
        val isVisible = !item.isAudioOnly && callbacks.isVideoVisible()
        when (val next = queue.afterVideo(related, isVisible)) {
            AfterVideo.Replay -> replay(positionMs = 0L)
            is AfterVideo.Play -> playQueued(next.videoId)
            AfterVideo.CountDown,
            AfterVideo.Stop -> callbacks.onControlsChanged()
        }
    }

    /** A stream is lost and can't be renewed. [wasPlaying] tells whether to go on after that. */
    suspend fun onStreamLost(wasPlaying: Boolean) {
        // What is being opened has streams of its own. Another video may be picked meanwhile.
        while (playJob?.isCompleted == false) playJob?.join()
        val isClosed = engine.currentItem?.id != settledItemId
        if (isClosed || !engine.streamFailed) return
        val request = requestAt(engine.positionMs) ?: return
        recover(request, startPaused = !wasPlaying)
    }

    fun saveWatchPosition(hasEnded: Boolean = false) {
        settledPosition(hasEnded)?.let(watchProgress::save)
    }

    private fun settledPosition(hasEnded: Boolean = false): PlaybackPosition? {
        val item = engine.currentItem?.takeIf { it.id == settledItemId } ?: return null
        return PlaybackPosition(
            videoId = item.id,
            positionMs = if (hasEnded) engine.durationMs else engine.positionMs,
            durationMs = engine.durationMs,
            audioOnly = item.isAudioOnly,
        )
    }

    fun dispose() {
        // [scope] is ending with the window, so this save can't be left to it.
        settledPosition()?.let(watchProgress::saveBlocking)
        settledItemId = null
        playJob?.cancel()
        seekJob?.cancel()
        playerDispatcher.close()
        playerExecutor.shutdown()
        playerExecutor.awaitTermination(DISPOSE_TIMEOUT_SECONDS, TimeUnit.SECONDS)
        engine.close()
    }

    private suspend fun start(
        request: PlayRequest,
        reason: StartReason,
        startPaused: Boolean,
    ) {
        saveWatchPosition()
        val source = QueueSource.of(request.playlistId, request.channelId)
        queue.open(source.takeIf { !request.preferOffline }, request.keepQueue)
        queue.isOffline = request.preferOffline
        if (reason != StartReason.RECOVERY) callbacks.onOpening()
        var waits = startPaused
        // What to open again if the stream turns out to be lost from the start.
        var again = request.takeIf { reason == StartReason.RECOVERY }
        try {
            // The recovery still knows about the previous video.
            val avoidsDirectLinks = reason != StartReason.NEW && recovery.avoidsDirectLinks
            val resolved = withContext(io) { itemResolver.resolve(request, avoidsDirectLinks) }
            val startMs = startPositionMs(request, resolved, reason)
            currentCoroutineContext().ensureActive()
            queue.updateCurrent(resolved.streamItem)
            related = resolved.streams?.relatedStreams.orEmpty()
            callbacks.onResolved(request, resolved)
            settledItemId = null
            val isNew = reason == StartReason.NEW
            if (isNew) {
                bindTrack(request, resolved)
                recovery.reset()
            }
            waits = startPaused || isNew && !preferences.startsPlaying(resolved.item.isAudioOnly)
            again =
                request.copy(timestampSeconds = startMs / MS_PER_SECOND, keepQueue = true).takeIf {
                    !resolved.isOffline
                }
            withContext(playerDispatcher) { engine.play(resolved.item, startMs, waits) }
            lost = null
            recovery.onRecovered()
            settledItemId = resolved.item.id
            watchProgress.recordStart(resolved.streamItem, startMs, resolved.item.isAudioOnly)
            // a recovery leaves the window as it is
            if (reason == StartReason.RECOVERY) callbacks.onControlsChanged()
            else callbacks.onStarted()
        } catch (e: CancellationException) {
            throw e
        } catch (
            @Suppress(
                "TooGenericExceptionCaught",
            ) // Stream/extraction/decode errors must notify and close, not crash.
            e: Exception,) {
            // Closed or replaced by now, so the failure is of no interest.
            currentCoroutineContext().ensureActive()
            onStartFailed(e, again, waits)
        }
    }

    /**
     * A stream may be lost before anything is played: YouTube refuses some links it has just given.
     * Without [again], or if it isn't a loss, the video can't be played.
     */
    private fun onStartFailed(e: Exception, again: PlayRequest?, startPaused: Boolean) {
        if (again == null || !StreamRecovery.isLoss(e)) {
            lost = null
            callbacks.onPlayFailed(e)
        } else {
            recover(again, startPaused)
        }
    }

    private fun recover(request: PlayRequest, startPaused: Boolean) {
        if (recovery.onLost() == RecoveryStep.REOPEN) return reopen(request, startPaused)
        lost = request
        callbacks.onStreamLost()
    }

    private suspend fun startPositionMs(
        request: PlayRequest,
        resolved: ResolvedDesktopItem,
        reason: StartReason,
    ): Long {
        val requestedMs = request.timestampSeconds * MS_PER_SECOND
        return when {
            // a live stream goes on where it is now
            reason == StartReason.RECOVERY && resolved.streams?.isLive == true -> 0L
            reason != StartReason.NEW || requestedMs > 0L -> requestedMs
            else ->
                watchProgress.resumePositionMs(
                    resolved.item.id,
                    resolved.streamItem.duration,
                    resolved.item.isAudioOnly,
                )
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
            channelId = resolved.streamItem.uploaderUrl,
            category = resolved.streams?.category,
        )
        // Not left to the collector: the engine must know about Music Removal before it starts.
        applySession(session.state.value)
    }

    private enum class StartReason {
        NEW,

        /** The same video from another position, or in another format. */
        REPLAY,

        /** The same video after its stream was lost. */
        RECOVERY,
    }

    private companion object {
        const val MS_PER_SECOND = 1_000L
        const val DISPOSE_TIMEOUT_SECONDS = 1L
    }
}

internal fun PlaybackSessionState.toSpeedState() = SpeedState(effectiveSpeed, isMusicRemovalEnabled)
