package com.github.libretube.domain

import com.github.libretube.api.obj.StreamItem
import com.github.libretube.api.obj.WatchHistoryEntryMetadata
import com.github.libretube.constants.WatchedRule
import com.github.libretube.data.settings.SettingsStore
import com.github.libretube.domain.settings.AppSettings
import com.github.libretube.repo.UserDataRepository
import kotlin.time.Clock
import kotlin.time.Duration.Companion.seconds
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

/** Where playback of [videoId] stands. An unknown time is zero or less, and is never saved. */
data class PlaybackPosition(
    val videoId: String,
    val positionMs: Long,
    val durationMs: Long,
    val audioOnly: Boolean = false,
)

/**
 * Records what was watched, and saves and restores where it stopped. The watch history switch
 * covers the history, and "Remembered playback positions" covers the positions: while that is off,
 * nothing is saved, and what was saved before is kept.
 *
 * @param scope runs the saves, so it must outlive the player that asks for them
 */
class WatchProgress(
    private val scope: CoroutineScope,
    private val settings: () -> SettingsStore,
    private val io: CoroutineDispatcher = Dispatchers.IO,
    private val userData: () -> UserDataRepository = { UserDataRepository.instance },
) {
    fun recordStart(item: StreamItem, positionMs: Long, audioOnly: Boolean) {
        if (!AppSettings.WatchHistory.read(settings())) return
        val entry = item.toWatchHistoryEntry(positionMs.takeIf { remembersPositions(audioOnly) })
        scope.launch(io) { runCatching { userData().addToWatchHistory(entry) } }
    }

    /**
     * Where to continue the video, or 0 when it is new, watched, live or not to be remembered.
     *
     * @param durationSeconds null if it isn't known, and 0 or less if the video is live
     */
    suspend fun resumePositionMs(
        videoId: String,
        durationSeconds: Long?,
        audioOnly: Boolean,
    ): Long {
        val isLive = durationSeconds != null && durationSeconds <= 0L
        if (isLive || !remembersPositions(audioOnly)) return 0L
        val saved =
            withContext(io) { runCatching { userData().getWatchPosition(videoId) }.getOrNull() }
        return saved?.takeUnless { WatchedRule.isVideoWatched(it, durationSeconds) } ?: 0L
    }

    fun save(position: PlaybackPosition) {
        val metadata = position.toMetadata() ?: return
        scope.launch(io) { save(metadata) }
    }

    /**
     * Saves before returning, for when [scope] is about to end. Bounded, so quitting never hangs.
     */
    fun saveBlocking(position: PlaybackPosition) {
        val metadata = position.toMetadata() ?: return
        runBlocking {
            withTimeoutOrNull(BlockingSaveTimeout) { withContext(io) { save(metadata) } }
        }
    }

    /**
     * Saves regularly for as long as it runs, so a crash or a forced stop loses at most one
     * interval. [playing] is null while nothing plays.
     */
    suspend fun keepSaving(playing: () -> PlaybackPosition?) {
        while (true) {
            delay(SaveInterval)
            playing()?.let(::save)
        }
    }

    private suspend fun save(metadata: WatchHistoryEntryMetadata) {
        runCatching { userData().updateWatchHistoryEntry(metadata) }
    }

    private fun PlaybackPosition.toMetadata(): WatchHistoryEntryMetadata? {
        if (durationMs <= 0L || positionMs <= 0L || !remembersPositions(audioOnly)) return null
        return WatchHistoryEntryMetadata(
            videoId = videoId,
            finished = WatchedRule.isVideoWatched(positionMs, durationMs / MS_PER_SECOND),
            addedDate = Clock.System.now().toEpochMilliseconds(),
            positionMillis = positionMs,
        )
    }

    private fun remembersPositions(audioOnly: Boolean): Boolean {
        val media = if (audioOnly) "audio" else "videos"
        return AppSettings.WatchPositions.read(settings()) in setOf("always", media)
    }

    private companion object {
        const val MS_PER_SECOND = 1_000L
        val BlockingSaveTimeout = 1.seconds
        val SaveInterval = 15.seconds
    }
}
