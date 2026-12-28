package com.github.libretube.domain

import com.github.libretube.data.settings.SettingsStore
import com.github.libretube.db.dao.SearchHistoryDao
import com.github.libretube.db.obj.SearchHistoryItem
import com.github.libretube.domain.settings.AppSettings
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

private const val MaxSearches = 20

/**
 * Saves [query] as the newest search in [history], unless the user turned that off. Whether it is
 * off is decided right away; [history] is only opened when there is something to save.
 */
fun CoroutineScope.rememberSearch(
    query: String,
    settings: SettingsStore,
    io: CoroutineDispatcher = Dispatchers.IO,
    history: () -> SearchHistoryDao,
) {
    val text = query.trim()
    if (text.isEmpty() || !AppSettings.SearchHistory.read(settings)) return
    launch(io) {
        with(history()) {
            insert(SearchHistoryItem(text))
            deleteAllExceptLatest(MaxSearches)
        }
    }
}
