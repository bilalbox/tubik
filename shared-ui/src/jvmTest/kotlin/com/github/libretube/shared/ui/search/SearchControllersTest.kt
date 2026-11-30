package com.github.libretube.shared.ui.search

import com.github.libretube.api.AllowlistMediaServiceRepository
import com.github.libretube.api.MediaServiceRepository
import com.github.libretube.api.obj.ContentItem
import com.github.libretube.api.obj.SearchResult
import com.github.libretube.api.obj.StreamItem
import com.github.libretube.constants.PreferenceKeys
import com.github.libretube.data.settings.InMemorySettingsStore
import com.github.libretube.db.obj.SearchHistoryItem
import com.github.libretube.db.obj.WatchPosition
import com.github.libretube.shared.ui.browse.AllowedChannel
import com.github.libretube.shared.ui.browse.BlockedChannel
import com.github.libretube.shared.ui.browse.BrowseFixture
import java.lang.reflect.Proxy
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SearchControllersTest {
    private val fixture = BrowseFixture()
    private val settings = InMemorySettingsStore()
    private val scope = CoroutineScope(SupervisorJob())
    private val requests = mutableListOf<String>()
    private var pages = listOf<SearchResult>()
    private var online = listOf<String>()
    private var fails = false
    private val requestThreads = mutableListOf<Thread>()

    /** YouTube, without any filtering. */
    private val youTube =
        Proxy.newProxyInstance(
            MediaServiceRepository::class.java.classLoader,
            arrayOf(MediaServiceRepository::class.java),
        ) { _, method, args ->
            val arguments = args.orEmpty().filterIsInstance<String>()
            requests += "${method.name} ${arguments.joinToString()}"
            requestThreads += Thread.currentThread()
            check(!fails) { "offline" }
            when (method.name) {
                "getSuggestions" -> online
                "getSearchResults" -> pages.first()
                "getSearchResultsNextPage" -> pages[arguments.last().toInt()]
                else -> error("unexpected ${method.name}")
            }
        } as MediaServiceRepository

    private fun source(media: MediaServiceRepository = youTube) =
        SearchSource({ media }, fixture.userData, fixture.accessControl) { ids ->
            ids.map { it == "downloaded" }
        }

    private val controller = SearchResultsController(scope, source(), "query")

    @After fun tearDown() = fixture.close()

    private fun until(condition: () -> Boolean) = runBlocking {
        withTimeout(5_000) { while (!condition()) delay(5) }
    }

    private fun settle(controller: SearchResultsController = this.controller) = runBlocking {
        delay(50)
        until { !controller.state.isLoading }
    }

    private fun item(
        id: String,
        channel: String = AllowedChannel,
        type: String = StreamItem.TYPE_STREAM,
    ) =
        ContentItem(
            url = id,
            type = type,
            thumbnail = "",
            title = id,
            name = id,
            uploaderUrl = channel,
            duration = 100,
        )

    private fun page(vararg items: ContentItem, next: Int? = null) =
        SearchResult(items.toList(), nextpage = next?.toString())

    private fun show() {
        controller.onShown()
        settle()
    }

    private fun ids() = controller.state.rows.map { it.id }

    @Test
    fun `with the Allowlist on no result of another channel is visible, whatever its type`() {
        fixture.storage.allowlistEnabled = true
        pages =
            listOf(
                page(
                    item("video"),
                    item("badVideo", BlockedChannel),
                    item("playlist", type = StreamItem.TYPE_PLAYLIST),
                    item("badPlaylist", BlockedChannel, StreamItem.TYPE_PLAYLIST),
                    item(AllowedChannel, type = StreamItem.TYPE_CHANNEL),
                    item(BlockedChannel, type = StreamItem.TYPE_CHANNEL),
                    item("unknown").copy(uploaderUrl = null),
                ),
            )
        show()
        assertEquals(listOf("video", "playlist", AllowedChannel), ids())
    }

    @Test
    fun `the app's filtering repository and the screen agree`() {
        fixture.storage.allowlistEnabled = true
        pages = listOf(page(item("video"), item("bad", BlockedChannel)))
        val media = AllowlistMediaServiceRepository(youTube, fixture.accessControl)
        val filtered = SearchResultsController(scope, source(media), "query")
        filtered.onShown()
        settle(filtered)
        assertFalse("bad" in filtered.state.rows.map { it.id })
    }

    @Test
    fun `results found without the Allowlist are gone as soon as it is on`() {
        pages = listOf(page(item("video"), item("bad", BlockedChannel)))
        show()
        assertEquals(listOf("video", "bad"), ids())
        fixture.storage.allowlistEnabled = true
        controller.onShown()
        assertFalse("bad" in ids())
        settle()
        assertEquals(listOf("video"), ids())
    }

    @Test
    fun `results leave when their channel is unsubscribed`() {
        fixture.storage.allowlistEnabled = true
        fixture.allowedChannels += BlockedChannel
        pages = listOf(page(item("video"), item("other", BlockedChannel)))
        show()
        assertEquals(listOf("video", "other"), ids())
        fixture.allowedChannels -= BlockedChannel
        controller.onShown()
        until { ids() == listOf("video") }
        assertEquals(1, requests.size)
    }

    @Test
    fun `later pages are filtered too`() {
        fixture.storage.allowlistEnabled = true
        pages = listOf(page(item("a"), next = 1), page(item("bad", BlockedChannel), item("b")))
        show()
        controller.loadMore()
        settle()
        assertEquals(listOf("a", "b"), ids())
    }

    @Test
    fun `pages the Allowlist hides completely are skipped, but not forever`() {
        fixture.storage.allowlistEnabled = true
        val hidden = item("bad", BlockedChannel)
        pages = listOf(page(hidden, next = 1), page(hidden, next = 2), page(item("c")))
        show()
        assertEquals(listOf("c"), ids())

        requests.clear()
        pages = listOf(page(hidden, next = 1), page(hidden, next = 1))
        controller.changeFilter(SearchFilter.VIDEOS)
        settle()
        controller.loadMore()
        settle()
        assertEquals(emptyList<String>(), ids())
        assertEquals(3, requests.size)
    }

    @Test
    fun `music is not offered with the Allowlist or Music Removal on`() {
        fixture.storage.musicRemovalEnabled = false
        pages = listOf(page(item("a")))
        show()
        assertEquals(SearchFilter.entries, controller.state.filters)
        controller.changeFilter(SearchFilter.MUSIC_SONGS)
        settle()
        assertEquals("getSearchResults query, music_songs", requests.last())

        fixture.storage.musicRemovalEnabled = true
        show()
        assertTrue(controller.state.filters.none { it.isMusic })
        assertEquals(SearchFilter.ALL, controller.state.filter)
        assertEquals("getSearchResults query, all", requests.last())
        controller.changeFilter(SearchFilter.MUSIC_SONGS)
        assertEquals(SearchFilter.ALL, controller.state.filter)

        fixture.storage.musicRemovalEnabled = false
        fixture.storage.allowlistEnabled = true
        show()
        assertTrue(controller.state.filters.none { it.isMusic })
    }

    @Test
    fun `filters are passed on under the names the service knows`() {
        assertEquals(
            listOf(
                "all",
                "videos",
                "channels",
                "playlists",
                "music_songs",
                "music_videos",
                "music_albums",
                "music_playlists",
                "music_artists",
            ),
            SearchFilter.entries.map { it.key },
        )
    }

    @Test
    fun `the same result on two pages is listed once and the end is reached`() {
        pages = listOf(page(item("a"), next = 1), page(item("a"), item("b")))
        show()
        controller.loadMore()
        settle()
        controller.loadMore()
        settle()
        assertEquals(listOf("a", "b"), ids())
        assertEquals(2, requests.size)
    }

    @Test
    fun `videos show how far they were watched and whether they are downloaded`() {
        runBlocking { fixture.database.watchPositionDao().insert(WatchPosition("a", 50_000)) }
        pages = listOf(page(item("a"), item("downloaded")))
        show()
        assertEquals(listOf(50_000L, null), controller.state.rows.map { it.positionMillis })
        assertEquals(listOf(false, true), controller.state.rows.map { it.isDownloaded })

        runBlocking { fixture.database.watchPositionDao().deleteByVideoId("a") }
        controller.onWatchedChanged()
        until { controller.state.rows.first().positionMillis == null }
    }

    @Test
    fun `a correction is offered`() {
        pages = listOf(page(item("a")).copy(suggestion = "better", corrected = true))
        show()
        assertEquals(SearchCorrection("better", true), controller.state.correction)
        pages = listOf(page(item("a")).copy(suggestion = ""))
        controller.changeFilter(SearchFilter.VIDEOS)
        settle()
        assertNull(controller.state.correction)
    }

    @Test
    fun `a failure can be retried from where it happened`() {
        fails = true
        show()
        assertTrue(controller.state.hasFailed)
        controller.loadMore()
        settle()
        assertEquals(1, requests.size)

        fails = false
        pages = listOf(page(item("a"), next = 1), page(item("b")))
        controller.retry()
        settle()
        assertEquals(listOf("a"), ids())
        fails = true
        controller.loadMore()
        settle()
        assertTrue(controller.state.hasFailed)
        assertEquals(listOf("a"), ids())
        fails = false
        controller.retry()
        settle()
        assertEquals(listOf("a", "b"), ids())
        assertFalse(controller.state.hasFailed)
    }

    private fun suggestionsSource(media: MediaServiceRepository = youTube) =
        SearchSuggestionsSource(
            { media },
            { fixture.database.searchHistoryDao() },
            fixture.accessControl,
            settings,
        )

    private fun suggestions(media: MediaServiceRepository = youTube) =
        SearchSuggestionsController(
            scope,
            suggestionsSource(media),
            debounceMillis = 0,
        )

    private fun addHistory(vararg queries: String) = runBlocking {
        queries.forEach { fixture.database.searchHistoryDao().insert(SearchHistoryItem(it)) }
    }

    private fun SearchSuggestionsController.queries() = rows.map { it.query }

    @Test
    fun `suggestions start with the matching history and have no duplicates`() {
        addHistory("planes", "Planets", "moon")
        online = listOf("Planets", "planet earth")
        val controller = suggestions()
        controller.changeQuery(" plan ")
        until { controller.rows.size == 3 }
        assertEquals(listOf("Planets", "planes", "planet earth"), controller.queries())
        assertEquals(listOf(true, true, false), controller.rows.map { it.isHistory })
        assertEquals(listOf("getSuggestions plan"), requests)
    }

    @Test
    fun `without a query the whole history is listed, newest first`() {
        addHistory("1", "2", "3", "4", "5", "6")
        val controller = suggestions()
        controller.changeQuery("")
        until { controller.rows.size == 6 }
        assertEquals(listOf("6", "5", "4", "3", "2", "1"), controller.queries())
        assertFalse(controller.showsEmptyHistory)
    }

    @Test
    fun `with a query at most five history entries are listed`() {
        addHistory("a1", "a2", "a3", "a4", "a5", "a6")
        val controller = suggestions()
        controller.changeQuery("a")
        until { controller.rows.size == 5 }
        assertEquals(listOf("a6", "a5", "a4", "a3", "a2"), controller.queries())
    }

    @Test
    fun `history entries can be forgotten`() {
        addHistory("a", "b")
        val controller = suggestions()
        until { controller.rows.size == 2 }
        controller.forget(controller.rows.first())
        until { controller.queries() == listOf("a") }
    }

    @Test
    fun `an empty history is explained`() {
        val controller = suggestions()
        until { controller.showsEmptyHistory }
        online = listOf("abc")
        controller.changeQuery("a")
        until { controller.queries() == listOf("abc") }
        assertFalse(controller.showsEmptyHistory)
    }

    @Test
    fun `no query leaves the device when suggestions are turned off`() {
        settings.putBoolean(PreferenceKeys.SEARCH_SUGGESTIONS, false)
        online = listOf("abc")
        val controller = suggestions()
        controller.changeQuery("a")
        until { controller.showsEmptyHistory }
        runBlocking { delay(100) }
        assertEquals(emptyList<String>(), requests)
        assertEquals(emptyList<String>(), controller.queries())
    }

    @Test
    fun `with the Allowlist on YouTube is not asked for suggestions`() {
        fixture.storage.allowlistEnabled = true
        online = listOf("from everywhere")
        val media = AllowlistMediaServiceRepository(youTube, fixture.accessControl)
        val controller = suggestions(media)
        controller.changeQuery("from")
        runBlocking { delay(200) }
        assertFalse("from everywhere" in controller.queries())
        assertTrue(requests.none { it.startsWith("getSuggestions") })
    }

    @Test
    fun `suggestions from before the Allowlist was turned on disappear at once`() {
        online = listOf("from everywhere")
        val media = AllowlistMediaServiceRepository(youTube, fixture.accessControl)
        val controller = suggestions(media)
        controller.changeQuery("from")
        until { "from everywhere" in controller.queries() }
        fixture.storage.allowlistEnabled = true
        controller.onShown()
        assertFalse("from everywhere" in controller.queries())
        runBlocking { delay(200) }
        assertFalse("from everywhere" in controller.queries())
    }

    @Test
    fun `requests don't block the screen's thread`() {
        pages = listOf(page(item("a"), next = 1), page(item("b")))
        online = listOf("planets")
        runBlocking {
            source().page("query", SearchFilter.ALL, null)
            source().page("query", SearchFilter.ALL, "1")
            suggestionsSource().suggestions("pla")
        }
        assertEquals(3, requestThreads.size)
        assertFalse(Thread.currentThread() in requestThreads)
    }
}
