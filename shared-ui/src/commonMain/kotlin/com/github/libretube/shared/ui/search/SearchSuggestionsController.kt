package com.github.libretube.shared.ui.search

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.github.libretube.api.MediaServiceRepository
import com.github.libretube.constants.PreferenceKeys
import com.github.libretube.data.settings.SettingsStore
import com.github.libretube.db.dao.SearchHistoryDao
import com.github.libretube.db.obj.SearchHistoryItem
import com.github.libretube.shared.ui.browse.online
import com.github.libretube.shared.ui.library.attempt
import com.github.libretube.util.AccessControl
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch

data class SuggestionRow(val query: String, val isHistory: Boolean)

/** Suggestions come from the Allowed Channels only while the Allowlist is on. */
class SearchSuggestionsSource(
    private val media: () -> MediaServiceRepository,
    private val history: () -> SearchHistoryDao,
    private val accessControl: AccessControl,
    private val settings: SettingsStore,
) {
    val isAllowlistOn: Boolean
        get() = accessControl.policy.allowlistEnabled

    val offersSuggestions: Boolean
        get() =
            accessControl.policy.areSearchSuggestionsEnabled(
                settings.getBoolean(PreferenceKeys.SEARCH_SUGGESTIONS, true),
            )

    fun history(): Flow<List<String>> = flow {
        emitAll(history.invoke().getAllNewestFirstFlow().map { all -> all.map { it.query } })
    }

    suspend fun suggestions(query: String): List<String> = attempt {
        online { media().getSuggestions(query) }
    }
        .orEmpty()

    suspend fun forget(query: String) = history.invoke().delete(SearchHistoryItem(query))
}

class SearchSuggestionsController(
    private val scope: CoroutineScope,
    private val source: SearchSuggestionsSource,
    private val debounceMillis: Long = DEBOUNCE_MILLIS,
) {
    var rows by mutableStateOf<List<SuggestionRow>>(emptyList())
        private set

    /** Whether there is nothing to show because nothing was searched for yet. */
    var showsEmptyHistory by mutableStateOf(false)
        private set

    private var query = ""
    private var history: List<String>? = null
    private var suggestions = emptyList<String>()
    private var job: Job? = null
    private var loadedWithAllowlist: Boolean? = null

    init {
        scope.launch {
            source
                .history()
                .catch { emit(emptyList()) }
                .collect {
                    history = it
                    update()
                }
        }
    }

    fun changeQuery(query: String) {
        val trimmed = query.trim()
        if (trimmed == this.query && loadedWithAllowlist == source.isAllowlistOn) return
        // suggestions from before the Allowlist was turned on must not stay
        if (loadedWithAllowlist != source.isAllowlistOn) suggestions = emptyList()
        loadedWithAllowlist = source.isAllowlistOn
        this.query = trimmed
        update()
        load()
    }

    /** Call whenever the screen is shown again: the Allowlist may have changed. */
    fun onShown() = changeQuery(query)

    private fun load() {
        job?.cancel()
        job = scope.launch {
            delay(debounceMillis)
            suggestions =
                if (query.isEmpty() || !source.offersSuggestions) emptyList()
                else source.suggestions(query)
            update()
        }
    }

    private fun update() {
        val all = history ?: return
        val matching =
            if (query.isEmpty()) all
            else all.filter { it.startsWith(query, ignoreCase = true) }.take(MAX_HISTORY)
        rows =
            (matching.map { SuggestionRow(it, isHistory = true) } +
                    suggestions.map { SuggestionRow(it, isHistory = false) })
                .distinctBy { it.query }
        showsEmptyHistory = all.isEmpty() && (query.isEmpty() || !source.offersSuggestions)
    }

    fun forget(row: SuggestionRow) {
        scope.launch { attempt { source.forget(row.query) } }
    }

    private companion object {
        const val DEBOUNCE_MILLIS = 250L
        const val MAX_HISTORY = 5
    }
}
