package com.github.libretube.shared.ui.downloads

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.github.libretube.constants.PreferenceKeys
import com.github.libretube.data.settings.SettingsStore
import com.github.libretube.shared.ui.library.attempt
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * @property openPlaylist the playlist whose videos are shown, in the playlist tab
 * @property active the files that are being downloaded
 */
data class DownloadsState(
    val tab: DownloadTab = DownloadTab.VIDEO,
    val openPlaylist: String? = null,
    val rows: List<DownloadRow> = emptyList(),
    val playlists: List<DownloadPlaylistRow> = emptyList(),
    val sort: DownloadSort = DownloadSort.NEWEST,
    val newestPlaylistsFirst: Boolean = false,
    val query: String = "",
    val active: Set<Int> = emptySet(),
    val isLoading: Boolean = true,
    val hasFailed: Boolean = false,
) {
    val playlist: DownloadPlaylistRow?
        get() = playlists.find { it.id == openPlaylist }

    val showsPlaylists: Boolean
        get() = tab == DownloadTab.PLAYLIST && playlist == null

    val shown: List<DownloadRow> by lazy {
        val ids = playlist?.videoIds.orEmpty()
        val inTab = rows.filter {
            if (tab == DownloadTab.PLAYLIST) it.id in ids else it.entry.tab == tab
        }
        val byEntry = inTab.associateBy { it.id }
        sort
            .sort(inTab.map { it.entry })
            .mapNotNull { byEntry[it.download.videoId] }
            .filter { matches(it.download.title) || matches(it.download.uploader) }
    }

    val shownPlaylists: List<DownloadPlaylistRow>
        get() =
            (if (newestPlaylistsFirst) playlists.reversed() else playlists).filter {
                matches(it.title)
            }

    fun isActive(row: DownloadRow): Boolean = row.entry.downloadItems.any { it.id in active }

    val canResume: Boolean
        get() = !showsPlaylists && shown.any { it.unfinished.isNotEmpty() && !isActive(it) }

    private fun matches(text: String) = text.contains(query, ignoreCase = true)
}

@Suppress("TooManyFunctions") // one per thing the user can do
class DownloadsController(
    private val scope: CoroutineScope,
    private val source: DownloadsSource,
    private val controller: DownloadController,
    private val settings: SettingsStore,
) {
    /** Whether the user is asked before everything is deleted. */
    var confirmsDeleteAll by mutableStateOf(false)

    var state by mutableStateOf(initialState())
        private set

    private var loadJob: Job? = null
    private var progressJob: Job? = null
    private var loadedWithAllowlist: Boolean? = null

    init {
        scope.launch { controller.events.collect { onEvent(it) } }
    }

    /** Call whenever the screen is shown again: the Allowlist or the downloads may have changed. */
    fun onShown() {
        if (loadedWithAllowlist != source.isAllowlistOn) {
            state =
                state.copy(
                    rows = emptyList(),
                    playlists = emptyList(),
                    openPlaylist = null,
                    isLoading = true,
                )
        }
        load()
    }

    fun load() {
        loadJob?.cancel()
        loadedWithAllowlist = source.isAllowlistOn
        loadJob = scope.launch { reload() }
    }

    private suspend fun reload() {
        val rows = attempt { source.downloads() }
        val playlists = attempt { source.playlists() }
        state =
            state.copy(
                rows = rows.orEmpty(),
                playlists = playlists.orEmpty(),
                isLoading = false,
                hasFailed = rows == null || playlists == null,
            )
        if (state.playlist == null) state = state.copy(openPlaylist = null)
    }

    private fun onEvent(event: DownloadEvent) {
        val active =
            if (event.isRunning) state.active + event.itemId else state.active - event.itemId
        if (active != state.active) state = state.copy(active = active)
        // there are many events per second
        if (progressJob?.isActive == true && event.isRunning) return
        val previous = progressJob
        progressJob = scope.launch {
            previous?.join()
            updateProgress(event.itemId)
            if (event.isRunning) delay(PROGRESS_MILLIS)
        }
    }

    private suspend fun updateProgress(itemId: Int) {
        val rows = state.rows.filter { row -> row.entry.downloadItems.any { it.id == itemId } }
        val item = rows.flatMap { it.entry.downloadItems }.find { it.id == itemId }
        // a new download, or one whose size has just become known
        if (item == null || item.downloadSize <= 0) return reload()
        val running = state.rows.filter { it in rows || state.isActive(it) }
        val updated = attempt { source.updated(running) }.orEmpty().associateBy { it.id }
        state =
            state.copy(
                rows =
                    state.rows.map {
                        updated[it.id]?.let { new -> it.copy(bytes = new.bytes) } ?: it
                    },
            )
    }

    fun selectTab(tab: DownloadTab) {
        state = state.copy(tab = tab)
    }

    fun openPlaylist(row: DownloadPlaylistRow) {
        state = state.copy(openPlaylist = row.id)
    }

    fun closePlaylist() {
        state = state.copy(openPlaylist = null)
    }

    fun search(query: String) {
        state = state.copy(query = query)
    }

    fun changeSort(sort: DownloadSort) {
        settings.putInt(PreferenceKeys.SELECTED_DOWNLOAD_SORT_TYPE, sort.ordinal)
        state = state.copy(sort = sort)
    }

    fun sortPlaylists(newestFirst: Boolean) {
        val value = if (newestFirst) 1 else 0
        settings.putInt(PreferenceKeys.SELECTED_DOWNLOAD_PLAYLIST_SORT_TYPE, value)
        state = state.copy(newestPlaylistsFirst = newestFirst)
    }

    fun toggle(row: DownloadRow) = controller.toggle(row.unfinished)

    fun resumeAll() = controller.resumeAll()

    fun delete(row: DownloadRow) = change { source.delete(listOf(row)) }

    /** Deletes what is shown, e.g. only what was searched for. */
    fun deleteAll(onlyWatched: Boolean) {
        val rows = state.shown
        change { source.delete(rows, onlyWatched) }
    }

    fun deletePlaylist(row: DownloadPlaylistRow, includeVideos: Boolean) = change {
        source.deletePlaylist(row.id, includeVideos)
    }

    private fun change(action: suspend () -> Unit) {
        scope.launch {
            attempt { action() }
            load()
        }
    }

    private fun initialState() =
        DownloadsState(
            sort =
                DownloadSort.entries.getOrElse(
                    settings.getInt(
                        PreferenceKeys.SELECTED_DOWNLOAD_SORT_TYPE,
                        DownloadSort.NEWEST.ordinal,
                    ),
                ) {
                    DownloadSort.NEWEST
                },
            newestPlaylistsFirst =
                settings.getInt(PreferenceKeys.SELECTED_DOWNLOAD_PLAYLIST_SORT_TYPE, 0) != 0,
        )

    private companion object {
        const val PROGRESS_MILLIS = 500L
    }
}
