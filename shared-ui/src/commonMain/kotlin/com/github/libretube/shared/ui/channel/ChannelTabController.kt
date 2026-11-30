package com.github.libretube.shared.ui.channel

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.github.libretube.api.obj.ChannelTab
import com.github.libretube.shared.ui.library.attempt
import com.github.libretube.shared.ui.search.SearchRow
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

data class ChannelTabState(
    val rows: List<SearchRow> = emptyList(),
    val isLoading: Boolean = false,
    val hasFailed: Boolean = false,
)

/** @param first the first page, if it came with the channel */
class ChannelTabController(
    private val scope: CoroutineScope,
    private val source: ChannelSource,
    private val channelId: String,
    private val tab: ChannelTab,
    private var first: ChannelPage? = null,
) {
    var state by mutableStateOf(ChannelTabState())
        private set

    private var next: String? = null
    private var hasStarted = false
    private var job: Job? = null

    fun loadMore() {
        val isDone = hasStarted && next == null
        if (isDone || state.hasFailed || job?.isActive == true) return
        state = state.copy(isLoading = true)
        job = scope.launch {
            var tries = 0
            var added: List<SearchRow>
            // the Allowlist may hide whole pages, but must not make this go on forever
            do {
                added = loadPage()
                tries++
                val canGoOn = next != null && !state.hasFailed
            } while (added.isEmpty() && canGoOn && tries < MAX_TRIES)
            if (added.isEmpty()) next = next.takeIf { state.hasFailed }
            state = state.copy(rows = (state.rows + added).distinctBy { it.key }, isLoading = false)
        }
    }

    private suspend fun loadPage(): List<SearchRow> {
        val page = first ?: attempt { source.page(channelId, tab, next) }
        first = null
        if (page == null) {
            state = state.copy(hasFailed = true)
            return emptyList()
        }
        hasStarted = true
        next = page.next
        return source.rows(page.items)
    }

    fun retry() {
        state = state.copy(hasFailed = false)
        loadMore()
    }

    fun cancel() {
        job?.cancel()
    }

    suspend fun hideNotAllowed() {
        val checked = state.rows
        val allowed = attempt { source.allowed(checked.map { it.item }) }.orEmpty().toSet()
        val hidden = checked.filter { it.item !in allowed }.toSet()
        // only drop rows: more may have been loaded in the meantime
        state = state.copy(rows = state.rows - hidden)
    }

    /** Reloads watch positions after a video was marked as watched or unwatched. */
    suspend fun updateWatched() {
        val items = state.rows.map { it.item }
        val updated = attempt { source.rows(items) }.orEmpty().associateBy { it.key }
        state = state.copy(rows = state.rows.map { updated[it.key] ?: it })
    }

    private companion object {
        const val MAX_TRIES = 3
    }
}
