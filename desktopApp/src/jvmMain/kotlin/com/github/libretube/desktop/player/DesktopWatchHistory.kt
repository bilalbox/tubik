package com.github.libretube.desktop.player

import com.github.libretube.api.obj.StreamItem
import com.github.libretube.api.obj.WatchHistoryEntryMetadata
import com.github.libretube.constants.PreferenceKeys
import com.github.libretube.constants.WatchedRule
import com.github.libretube.data.settings.SettingsStore
import com.github.libretube.repo.UserDataRepository
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch

/** Records desktop playback starts and saves watch positions when enabled in [settings]. */
internal class DesktopWatchHistory(
    private val scope: CoroutineScope,
    private val settings: SettingsStore,
    private val io: CoroutineDispatcher,
    private val userData: () -> UserDataRepository,
) {
    fun recordStart(streamItem: StreamItem, timestampSeconds: Long) {
        if (!settings.getBoolean(PreferenceKeys.WATCH_HISTORY_TOGGLE, true)) return
        val positionMs = timestampSeconds * MS_PER_SECOND
        scope.launch(io) {
            val _ = runCatching {
                userData().addToWatchHistory(streamItem.toWatchHistoryEntry(positionMs))
            }
        }
    }

    fun savePosition(
        videoId: String?,
        positionMs: Long,
        durationMs: Long,
        finishedOverride: Boolean = false,
    ) {
        val enabled = settings.getBoolean(PreferenceKeys.WATCH_HISTORY_TOGGLE, true)
        val hasPosition = videoId != null && durationMs > 0L && positionMs > 0L
        if (!enabled || !hasPosition) return
        val metadata =
            WatchHistoryEntryMetadata(
                videoId = videoId,
                finished =
                    finishedOverride ||
                        WatchedRule.isVideoWatched(positionMs, durationMs / MS_PER_SECOND),
                addedDate = System.currentTimeMillis(),
                positionMillis = positionMs,
            )
        scope.launch(io) {
            val _ = runCatching { userData().updateWatchHistoryEntry(metadata) }
        }
    }

    private companion object {
        const val MS_PER_SECOND = 1_000L
    }
}
