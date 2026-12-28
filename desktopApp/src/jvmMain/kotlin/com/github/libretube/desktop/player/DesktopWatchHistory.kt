package com.github.libretube.desktop.player

import com.github.libretube.api.obj.StreamItem
import com.github.libretube.api.obj.WatchHistoryEntryMetadata
import com.github.libretube.constants.PreferenceKeys
import com.github.libretube.constants.WatchedRule
import com.github.libretube.data.settings.SettingsStore
import com.github.libretube.extensions.toID
import com.github.libretube.repo.UserDataRepository
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

/** Where playback of [videoId] stands. */
internal data class DesktopWatchPosition(
    val videoId: String,
    val positionMs: Long,
    val durationMs: Long,
    val audioOnly: Boolean = false,
    val finishedOverride: Boolean = false,
)

/**
 * Records desktop playback starts, and saves and restores watch positions. As on Android, the watch
 * history switch covers the history and "Remembered playback positions" covers the positions.
 */
internal class DesktopWatchHistory(
    private val scope: CoroutineScope,
    private val settings: SettingsStore,
    private val io: CoroutineDispatcher,
    private val userData: () -> UserDataRepository,
) {
    fun recordStart(streamItem: StreamItem, positionMs: Long, audioOnly: Boolean = false) {
        if (!settings.getBoolean(PreferenceKeys.WATCH_HISTORY_TOGGLE, true)) return
        val position = positionMs.takeIf { remembersPositions(audioOnly) }
        scope.launch(io) {
            runCatching { userData().addToWatchHistory(streamItem.toWatchHistoryEntry(position)) }
        }
    }

    /** Where to continue [streamItem], or 0 when it is new, watched or not to be remembered. */
    suspend fun resumePositionMs(streamItem: StreamItem, audioOnly: Boolean): Long {
        val videoId = streamItem.url?.toID()
        val durationSeconds = streamItem.duration ?: 0L
        if (videoId == null || durationSeconds <= 0L || !remembersPositions(audioOnly)) return 0L
        val saved =
            withContext(io) { runCatching { userData().getWatchPosition(videoId) }.getOrNull() }
        return saved?.takeUnless { WatchedRule.isVideoWatched(it, durationSeconds) } ?: 0L
    }

    fun savePosition(position: DesktopWatchPosition) {
        val metadata = position.toMetadata() ?: return
        scope.launch(io) { save(metadata) }
    }

    /**
     * Saves before returning, for when [scope] is about to end. Bounded, so quitting never hangs.
     */
    fun savePositionBlocking(position: DesktopWatchPosition) {
        val metadata = position.toMetadata() ?: return
        runBlocking {
            withTimeoutOrNull(BLOCKING_SAVE_TIMEOUT_MS) { withContext(io) { save(metadata) } }
        }
    }

    private suspend fun save(metadata: WatchHistoryEntryMetadata) {
        runCatching { userData().updateWatchHistoryEntry(metadata) }
    }

    private fun DesktopWatchPosition.toMetadata(): WatchHistoryEntryMetadata? {
        if (durationMs <= 0L || positionMs <= 0L || !remembersPositions(audioOnly)) return null
        return WatchHistoryEntryMetadata(
            videoId = videoId,
            finished =
                finishedOverride ||
                    WatchedRule.isVideoWatched(positionMs, durationMs / MS_PER_SECOND),
            addedDate = System.currentTimeMillis(),
            positionMillis = positionMs,
        )
    }

    private fun remembersPositions(audioOnly: Boolean): Boolean {
        val media = if (audioOnly) "audio" else "videos"
        return settings.getString(PreferenceKeys.WATCH_POSITIONS, "always") in
            setOf("always", media)
    }

    private companion object {
        const val MS_PER_SECOND = 1_000L
        const val BLOCKING_SAVE_TIMEOUT_MS = 1_000L
    }
}
