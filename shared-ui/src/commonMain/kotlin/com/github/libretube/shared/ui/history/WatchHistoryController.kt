package com.github.libretube.shared.ui.history

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.github.libretube.api.obj.StreamItem
import com.github.libretube.api.obj.WatchHistoryEntry
import com.github.libretube.constants.PreferenceKeys
import com.github.libretube.data.settings.SettingsStore
import com.github.libretube.enums.WatchHistoryStatus
import com.github.libretube.repo.UserDataRepository
import com.github.libretube.shared.ui.library.attempt
import com.github.libretube.util.AccessControl
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

data class HistoryRow(
    val entry: WatchHistoryEntry,
    val isDownloaded: Boolean,
    val positionMillis: Long?,
) {
    val video: StreamItem
        get() = entry.video

    val videoId: String
        get() = entry.metadata.videoId
}

/** @property areDownloaded whether each of the given videos is downloaded, in the same order */
class WatchHistorySource(
    private val userData: UserDataRepository,
    private val accessControl: AccessControl,
    private val areDownloaded: suspend (List<String>) -> List<Boolean>,
    private val clearWatchPositions: suspend () -> Unit,
) {
    val isAllowlistOn: Boolean
        get() = accessControl.policy.allowlistEnabled

    suspend fun page(cursor: Any?, status: WatchHistoryStatus): Pair<List<HistoryRow>, Any?> {
        val (entries, next) = userData.getWatchHistory(PAGE_SIZE, cursor, status)
        val ids = entries.map { it.metadata.videoId }
        val downloaded = attempt { areDownloaded(ids) }
        val rows = entries.mapIndexed { index, entry ->
            HistoryRow(
                entry,
                downloaded?.getOrNull(index) == true,
                entry.metadata.positionMillis,
            )
        }
        return rows to next
    }

    /** The rows that may still be shown, e.g. after a channel was unsubscribed. */
    suspend fun allowed(rows: List<HistoryRow>): List<HistoryRow> {
        val allowed = accessControl.snapshot().filterWatchHistoryEntries(rows.map { it.entry })
        val ids = allowed.mapTo(mutableSetOf()) { it.metadata.videoId }
        return rows.filter { it.videoId in ids }
    }

    suspend fun remove(videoId: String) = userData.removeFromWatchHistory(videoId)

    suspend fun clear(alsoPositions: Boolean) {
        userData.clearWatchHistory()
        if (alsoPositions) clearWatchPositions()
    }

    private companion object {
        const val PAGE_SIZE = 10
    }
}

class WatchHistoryController(
    private val scope: CoroutineScope,
    private val source: WatchHistorySource,
    private val settings: SettingsStore,
) {
    /** Whether the user is asked before the history is cleared. */
    var confirmsClear by mutableStateOf(false)

    var rows by mutableStateOf<List<HistoryRow>>(emptyList())
        private set

    var isLoading by mutableStateOf(false)
        private set

    var status by mutableStateOf(storedStatus())
        private set

    /** Whether everything was loaded or loading failed; scrolling then loads nothing more. */
    private var isDone = false
    private var cursor: Any? = null
    private var job: Job? = null
    private var loadedWithAllowlist: Boolean? = null

    /** Call whenever the screen is shown again: the Allowlist or its channels may have changed. */
    fun onShown() {
        if (loadedWithAllowlist != source.isAllowlistOn) restart() else hideNotAllowed()
    }

    private fun hideNotAllowed() {
        scope.launch {
            val checked = rows
            val hidden = checked - attempt { source.allowed(checked) }.orEmpty().toSet()
            // only drop rows: more may have been loaded in the meantime
            rows = rows - hidden.toSet()
        }
    }

    fun changeStatus(continueWatching: Boolean, finished: Boolean) {
        status =
            when {
                continueWatching == finished -> WatchHistoryStatus.ALL
                continueWatching -> WatchHistoryStatus.CONTINUE_WATCHING
                else -> WatchHistoryStatus.FINISHED
            }
        settings.putInt(PreferenceKeys.SELECTED_HISTORY_STATUS_FILTER, status.ordinal)
        restart()
    }

    private fun restart() {
        job?.cancel()
        loadedWithAllowlist = source.isAllowlistOn
        cursor = null
        isDone = false
        rows = emptyList()
        job = null
        loadMore()
    }

    fun loadMore() {
        if (isDone || job?.isActive == true) return
        isLoading = true
        job = scope.launch {
            var added = emptyList<HistoryRow>()
            // the Allowlist may hide a whole page
            while (added.isEmpty() && !isDone) {
                val page = attempt { source.page(cursor, status) }
                cursor = page?.second
                isDone = cursor == null
                added = page?.first.orEmpty()
            }
            rows = (rows + added).distinctBy { it.videoId }
            isLoading = false
        }
    }

    fun onWatchedChanged(videoId: String, isWatched: Boolean) {
        val leavesList = !isWatched || status == WatchHistoryStatus.CONTINUE_WATCHING
        rows =
            if (leavesList) rows.filter { it.videoId != videoId }
            else
                rows.map {
                    if (it.videoId == videoId) it.copy(positionMillis = Long.MAX_VALUE) else it
                }
    }

    fun remove(row: HistoryRow) {
        rows = rows - row
        scope.launch { attempt { source.remove(row.videoId) } }
    }

    fun clear(alsoPositions: Boolean) {
        job?.cancel()
        isDone = true
        isLoading = false
        rows = emptyList()
        scope.launch { attempt { source.clear(alsoPositions) } }
    }

    private fun storedStatus(): WatchHistoryStatus =
        WatchHistoryStatus.entries.getOrElse(
            settings.getInt(PreferenceKeys.SELECTED_HISTORY_STATUS_FILTER, 0),
        ) {
            WatchHistoryStatus.ALL
        }
}
