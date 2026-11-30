package com.github.libretube.shared.ui.search

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.github.libretube.api.MediaServiceRepository
import com.github.libretube.api.obj.ContentItem
import com.github.libretube.api.obj.SearchResult
import com.github.libretube.api.obj.StreamItem
import com.github.libretube.extensions.toID
import com.github.libretube.repo.UserDataRepository
import com.github.libretube.shared.ui.browse.online
import com.github.libretube.shared.ui.library.attempt
import com.github.libretube.util.AccessControl
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

/** What is searched for; [key] is the name the search service knows it by. */
enum class SearchFilter(val key: String, val isMusic: Boolean = false) {
    ALL("all"),
    VIDEOS("videos"),
    CHANNELS("channels"),
    PLAYLISTS("playlists"),
    MUSIC_SONGS("music_songs", isMusic = true),
    MUSIC_VIDEOS("music_videos", isMusic = true),
    MUSIC_ALBUMS("music_albums", isMusic = true),
    MUSIC_PLAYLISTS("music_playlists", isMusic = true),
    MUSIC_ARTISTS("music_artists", isMusic = true),
}

data class SearchRow(
    val item: ContentItem,
    val positionMillis: Long? = null,
    val isDownloaded: Boolean = false,
) {
    val id: String
        get() = item.url.toID()

    val key: String
        get() = "${item.type}:$id"
}

/** @property isApplied whether the results are already those for [query] */
data class SearchCorrection(val query: String, val isApplied: Boolean)

/** Search results, of which only what the Allowlist lets the user see gets through. */
class SearchSource(
    private val media: () -> MediaServiceRepository,
    private val userData: UserDataRepository,
    private val accessControl: AccessControl,
    private val areDownloaded: suspend (List<String>) -> List<Boolean>,
) {
    val isAllowlistOn: Boolean
        get() = accessControl.policy.allowlistEnabled

    val hidesMusic: Boolean
        get() = accessControl.policy.shouldHideMusicSearchChips

    suspend fun page(query: String, filter: SearchFilter, nextPage: String?): SearchResult =
        online {
            if (nextPage == null) media().getSearchResults(query, filter.key)
            else media().getSearchResultsNextPage(query, filter.key, nextPage)
        }

    suspend fun allowed(items: List<ContentItem>): List<ContentItem> {
        val snapshot = accessControl.snapshot()
        return items.filter(snapshot::isContentItemAllowed)
    }

    suspend fun rows(items: List<ContentItem>): List<SearchRow> =
        contentRows(allowed(items), userData, areDownloaded)
}

/** The rows of [items], with how far the videos among them were watched. */
internal suspend fun contentRows(
    items: List<ContentItem>,
    userData: UserDataRepository,
    areDownloaded: suspend (List<String>) -> List<Boolean>,
): List<SearchRow> {
    val ids = items.filter { it.type == StreamItem.TYPE_STREAM }.map { it.url.toID() }
    val positions = attempt { userData.getWatchPositions(ids) }.orEmpty()
    val downloaded = attempt { ids.zip(areDownloaded(ids)).toMap() }.orEmpty()
    return items.map {
        val id = it.url.toID()
        if (it.type == StreamItem.TYPE_STREAM) SearchRow(it, positions[id], downloaded[id] == true)
        else SearchRow(it)
    }
}

data class SearchState(
    val rows: List<SearchRow> = emptyList(),
    val filter: SearchFilter = SearchFilter.ALL,
    val filters: List<SearchFilter> = SearchFilter.entries,
    val correction: SearchCorrection? = null,
    val isLoading: Boolean = false,
    val hasFailed: Boolean = false,
)

class SearchResultsController(
    private val scope: CoroutineScope,
    private val source: SearchSource,
    private val query: String,
) {
    var state by mutableStateOf(SearchState())
        private set

    /** Increases whenever the list has to be shown from its start. */
    var restarts by mutableIntStateOf(0)
        private set

    private var nextPage: String? = null
    private var hasStarted = false
    private var job: Job? = null
    private var loadedWithAllowlist: Boolean? = null

    /** Call whenever the screen is shown again: the Allowlist or Music Removal may have changed. */
    fun onShown() {
        val filters = SearchFilter.entries.filter { !it.isMusic || !source.hidesMusic }
        val filter = state.filter.takeIf { it in filters } ?: SearchFilter.ALL
        val mustRestart = loadedWithAllowlist != source.isAllowlistOn || filter != state.filter
        state = state.copy(filters = filters)
        if (mustRestart) restart(filter) else hideNotAllowed()
    }

    private fun hideNotAllowed() {
        scope.launch {
            val checked = state.rows
            val allowed = attempt { source.allowed(checked.map { it.item }) }.orEmpty().toSet()
            val hidden = checked.filter { it.item !in allowed }.toSet()
            // only drop rows: more may have been loaded in the meantime
            state = state.copy(rows = state.rows - hidden)
        }
    }

    fun changeFilter(filter: SearchFilter) {
        if (filter != state.filter && filter in state.filters) restart(filter)
    }

    fun retry() {
        if (state.rows.isEmpty()) restart(state.filter)
        else {
            state = state.copy(hasFailed = false)
            loadMore()
        }
    }

    private fun restart(filter: SearchFilter) {
        job?.cancel()
        job = null
        loadedWithAllowlist = source.isAllowlistOn
        nextPage = null
        hasStarted = false
        state = SearchState(filter = filter, filters = state.filters)
        restarts++
        loadMore()
    }

    fun loadMore() {
        val isDone = hasStarted && nextPage == null
        if (isDone || state.hasFailed || job?.isActive == true) return
        state = state.copy(isLoading = true)
        job = scope.launch {
            var tries = 0
            var added: List<SearchRow>
            // the Allowlist may hide whole pages, but must not make this go on forever
            do {
                added = loadPage()
                tries++
                val canGoOn = nextPage != null && !state.hasFailed
            } while (added.isEmpty() && canGoOn && tries < MAX_TRIES)
            if (added.isEmpty()) nextPage = nextPage.takeIf { state.hasFailed }
            state =
                state.copy(
                    rows = (state.rows + added).distinctBy { it.key },
                    isLoading = false,
                )
        }
    }

    private suspend fun loadPage(): List<SearchRow> {
        val isFirst = !hasStarted
        val page = attempt { source.page(query, state.filter, nextPage) }
        if (page == null) {
            state = state.copy(hasFailed = true)
            return emptyList()
        }
        hasStarted = true
        nextPage = page.nextpage
        if (isFirst) {
            val corrected = page.suggestion?.takeIf { it.isNotEmpty() }
            state = state.copy(correction = corrected?.let { SearchCorrection(it, page.corrected) })
        }
        return source.rows(page.items)
    }

    /** Reloads watch positions after a video was marked as watched or unwatched. */
    fun onWatchedChanged() {
        scope.launch {
            val checked = state.rows
            val updated = attempt {
                source.rows(checked.map { it.item })
            }
                .orEmpty()
                .associateBy { it.key }
            state = state.copy(rows = state.rows.map { updated[it.key] ?: it })
        }
    }

    private companion object {
        const val MAX_TRIES = 3
    }
}
