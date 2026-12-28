package com.github.libretube.domain

import com.github.libretube.data.settings.InMemorySettingsStore
import com.github.libretube.db.createInMemoryJvmAppDatabase
import com.github.libretube.domain.settings.AppSettings
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Test

class SearchHistoryTest {
    private val settings = InMemorySettingsStore()
    private val database = createInMemoryJvmAppDatabase()
    private val dao = database.searchHistoryDao()

    @After fun tearDown() = database.close()

    /** Searches for [queries] one after the other. */
    private fun search(vararg queries: String) = runBlocking {
        queries.forEach { query -> coroutineScope { rememberSearch(query, settings) { dao } } }
        dao.getAll().map { it.query }
    }

    @Test
    fun `nothing is saved while the search history is off`() {
        AppSettings.SearchHistory.write(settings, false)
        assertEquals(emptyList<String>(), search("cats"))
    }

    @Test
    fun `turning the history off right after a search doesn't lose it, nor the reverse`() {
        runBlocking {
            rememberSearch("before", settings) { dao }
            AppSettings.SearchHistory.write(settings, false)
            rememberSearch("after", settings) { dao }
            AppSettings.SearchHistory.write(settings, true)
        }
        assertEquals(listOf("before", "now"), search("now"))
    }

    @Test
    fun `searches are trimmed, blank ones are left out and only the newest 20 stay`() {
        val searches = (1..21).map { " search $it " }
        assertEquals((2..21).map { "search $it" }, search("  ", *searches.toTypedArray()))
    }
}
