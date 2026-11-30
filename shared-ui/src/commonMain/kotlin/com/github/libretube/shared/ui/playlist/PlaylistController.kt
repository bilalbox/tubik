package com.github.libretube.shared.ui.playlist

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.github.libretube.api.obj.Playlist
import com.github.libretube.api.obj.StreamItem
import com.github.libretube.constants.PreferenceKeys
import com.github.libretube.data.settings.SettingsStore
import com.github.libretube.db.obj.Series
import com.github.libretube.db.obj.SeriesOrder
import com.github.libretube.extensions.toID
import com.github.libretube.repo.seriesQueue
import com.github.libretube.shared.ui.library.attempt
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

/** Everything that can be done on the screen of a playlist or Series. */
@Suppress("TooManyFunctions") // one per thing the user can do
class PlaylistController(
    private val scope: CoroutineScope,
    private val source: PlaylistSource,
    private val following: PlaylistFollowing,
    private val settings: SettingsStore,
) {
    var state by mutableStateOf(PlaylistState(source.type, sort = storedSort()))
        private set

    var undoable by mutableStateOf<RemovedVideo?>(null)
        private set

    private var next: String? = null
    private var lastKey = 0
    private var job: Job? = null
    private var followJob: Job? = null
    private var removeJob: Job? = null
    private var loadedWithAllowlist: Boolean? = null

    /** Call whenever the screen is shown again: the Allowlist or the playlist may have changed. */
    fun onShown() {
        when {
            loadedWithAllowlist != source.isAllowlistOn -> {
                undoable = null
                state = PlaylistState(source.type, sort = state.sort, query = state.query)
                load()
            }
            // videos may have been added to it
            state.isOwn && job?.isActive != true -> load()
            else -> scope.launch { hideNotAllowed() }
        }
    }

    private suspend fun hideNotAllowed() {
        val playlist = state.playlist ?: return
        val isAllowed = attempt { following.isOwnerAllowed(playlist) } == true
        val checked = state.rows
        val allowed = attempt { source.allowed(checked.map { it.item }) }.orEmpty().toSet()
        val hidden = checked.filter { it.item !in allowed }.toSet()
        // only drop rows: more may have been loaded in the meantime
        state =
            state.copy(
                rows = state.rows - hidden,
                isOwnerAllowed = isAllowed,
                canFollow = isAllowed && !state.isOwn,
            )
        updateSeries()
    }

    /** Loads the playlist again; what is shown stays until then. */
    private fun load() {
        job?.cancel()
        loadedWithAllowlist = source.isAllowlistOn
        state = state.copy(isLoading = true, hasFailed = false)
        job = scope.launch {
            removeJob?.join()
            updateSeries()
            // opening a Series clears its new-episode dot
            state.series?.let { series ->
                attempt { if (following.isVisible(series)) following.markOpened() }
            }
            val playlist = attempt { source.playlist() }
            if (playlist == null) {
                state = state.copy(isLoading = false, hasFailed = true)
                return@launch
            }
            next = playlist.nextpage
            val rows = rows(playlist.relatedStreams)
            val isAllowed = attempt { following.isOwnerAllowed(playlist) } == true
            state =
                state.copy(
                    playlist = playlist,
                    isOwnerAllowed = isAllowed,
                    canFollow = isAllowed && !state.isOwn,
                    rows = rows,
                    hasMore = next != null,
                    isLoading = false,
                )
            // not part of loading, so that the next page doesn't have to wait for it
            scope.launch { updateMetadata(playlist) }
        }
    }

    fun loadMore() {
        val isBusy = job?.isActive == true || state.hasFailed
        if (state.isOwn || next == null || isBusy) return
        state = state.copy(isLoading = true)
        job = scope.launch {
            var tries = 0
            var added: List<PlaylistRow>
            // the Allowlist may hide whole pages, but must not make this go on forever
            do {
                added = loadPage()
                tries++
                val canGoOn = next != null && !state.hasFailed
            } while (added.isEmpty() && canGoOn && tries < MAX_TRIES)
            if (added.isEmpty() && !state.hasFailed) next = null
            state = state.copy(rows = state.rows + added, hasMore = next != null, isLoading = false)
        }
    }

    private suspend fun loadPage(): List<PlaylistRow> {
        val page = next?.let { attempt { source.page(it) } }
        if (page == null) state = state.copy(hasFailed = true) else next = page.nextpage
        return rows(page?.relatedStreams.orEmpty())
    }

    fun retry() {
        if (state.playlist == null) return load()
        state = state.copy(hasFailed = false)
        if (state.isOwn) load() else loadMore()
    }

    private suspend fun rows(items: List<StreamItem>): List<PlaylistRow> {
        val allowed = attempt { source.allowed(items) }.orEmpty()
        return withProgress(allowed.map { PlaylistRow(++lastKey, it) })
    }

    private suspend fun withProgress(rows: List<PlaylistRow>): List<PlaylistRow> {
        val items = rows.map { it.item }
        val positions = attempt { source.positions(items) }.orEmpty()
        val downloaded = attempt { source.downloaded(items) }.orEmpty()
        return rows.map {
            it.copy(
                positionMillis = positions[it.videoId],
                isDownloaded = it.videoId in downloaded,
            )
        }
    }

    /** Reloads watch positions after a video was marked as watched or unwatched. */
    fun onWatchedChanged() {
        scope.launch {
            val updated = withProgress(state.rows).associateBy { it.key }
            state = state.copy(rows = state.rows.map { updated[it.key] ?: it })
        }
    }

    /** Call after the playlist was followed or unfollowed elsewhere. */
    fun onFollowedChanged() {
        scope.launch { updateSeries() }
    }

    private suspend fun updateSeries() {
        attempt { listOf(following.series()) }?.let { state = state.copy(series = it.single()) }
    }

    /** If the playlist is a followed Series, keep its name, thumbnail and count current. */
    private suspend fun updateMetadata(playlist: Playlist) = updateStored {
        it.copy(
            playlistName = playlist.name,
            thumbnailUrl = playlist.thumbnailUrl,
            videos = playlist.videos,
        )
    }

    /** Changes the Series as it is stored now: it may have been opened or checked since. */
    private suspend fun updateStored(change: (Series) -> Series) {
        attempt {
            val stored = following.series()
            val changed = stored?.takeIf { following.isVisible(it) }?.let(change)
            if (changed != null && changed != stored) following.update(changed)
        }
        updateSeries()
    }

    fun toggleFollowed() {
        val playlist = state.playlist ?: return
        val follow = state.series == null
        if (followJob?.isActive == true || (follow && !state.canFollow)) return
        followJob = scope.launch {
            attempt { following.setFollowed(playlist, follow) }
            // following may have been refused
            updateSeries()
            if (follow && state.series == null) hideNotAllowed()
        }
    }

    fun changeOrder(order: SeriesOrder) {
        state = state.copy(series = state.series?.copy(seriesOrder = order.name))
        scope.launch { updateStored { it.copy(seriesOrder = order.name) } }
    }

    fun changeSort(sort: PlaylistSort) {
        settings.putInt(PreferenceKeys.PLAYLIST_SORT_ORDER, sort.ordinal)
        state = state.copy(sort = sort)
    }

    fun search(query: String) {
        state = state.copy(query = query)
    }

    fun onEdited(name: String?, description: String?) {
        val playlist = state.playlist ?: return
        state =
            state.copy(
                playlist =
                    playlist.copy(
                        name = name ?: playlist.name,
                        description = description ?: playlist.description,
                    ),
            )
    }

    /**
     * What to play, from [start] or else from the beginning. A Series continues with the next
     * unwatched video in its order.
     */
    suspend fun queue(start: PlaylistRow?): List<StreamItem> {
        val sorted = attempt { source.allowed(state.sorted.map { it.item }) }.orEmpty()
        if (state.series == null) return sorted
        val watched = source.watched(sorted)
        return seriesQueue(sorted, start?.item) { it.url.orEmpty().toID() in watched }
    }

    suspend fun shuffledQueue(): List<StreamItem> = attempt {
        source.allowed(state.rows.map { it.item })
    }
        .orEmpty()
        .shuffled()

    fun remove(row: PlaylistRow) {
        val index = state.rows.indexOfFirst { it.key == row.key }
        if (!state.isOwn || index < 0) return
        state = state.copy(rows = state.rows.filter { it.key != row.key })
        val removed = RemovedVideo(row, index)
        val previous = removeJob
        removeJob = scope.launch {
            previous?.join()
            if (attempt { source.remove(row.item) } == null) putBack(removed)
            else undoable = removed
        }
    }

    fun undo() {
        val removed = undoable ?: return
        undoable = null
        val previous = removeJob
        removeJob = scope.launch {
            previous?.join()
            val isAdded = attempt { source.add(removed.row.item) } != null
            val isAllowed =
                attempt { source.allowed(listOf(removed.row.item)) }?.isNotEmpty() == true
            if (isAdded && isAllowed) putBack(removed)
        }
    }

    fun onUndoDismissed(removed: RemovedVideo) {
        if (undoable == removed) undoable = null
    }

    private fun putBack(removed: RemovedVideo) {
        val rows = state.rows
        // it may have been loaded again in the meantime
        if (rows.any { it.videoId == removed.row.videoId }) return
        val index = removed.index.coerceAtMost(rows.size)
        // a new key, so that the row isn't still swiped away
        val row = removed.row.copy(key = ++lastKey)
        state = state.copy(rows = rows.take(index) + row + rows.drop(index))
    }

    private fun storedSort(): PlaylistSort =
        PlaylistSort.entries.getOrElse(settings.getInt(PreferenceKeys.PLAYLIST_SORT_ORDER, 0)) {
            PlaylistSort.LEAST_RECENT
        }

    private companion object {
        const val MAX_TRIES = 3
    }
}
