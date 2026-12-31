package com.github.libretube.shared.ui.browse

import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotSelected
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.hasScrollAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeLeft
import com.github.libretube.api.obj.Playlists
import com.github.libretube.api.obj.StreamItem
import com.github.libretube.data.settings.InMemorySettingsStore
import com.github.libretube.db.obj.Series
import com.github.libretube.enums.ContentFilter
import com.github.libretube.shared.ui.feed.FeedActions
import com.github.libretube.shared.ui.feed.FeedChoices
import com.github.libretube.shared.ui.feed.FeedContent
import com.github.libretube.shared.ui.feed.FeedController
import com.github.libretube.shared.ui.feed.FeedGroups
import com.github.libretube.shared.ui.feed.FeedHost
import com.github.libretube.shared.ui.feed.FeedLoading
import com.github.libretube.shared.ui.feed.FeedRows
import com.github.libretube.shared.ui.feed.FeedScreen
import com.github.libretube.shared.ui.feed.FeedSort
import com.github.libretube.shared.ui.feed.FeedSource
import com.github.libretube.shared.ui.feed.FeedState
import com.github.libretube.shared.ui.feed.VideoLabelKind
import com.github.libretube.shared.ui.history.HistoryRow
import com.github.libretube.shared.ui.history.WatchHistoryController
import com.github.libretube.shared.ui.history.WatchHistoryHost
import com.github.libretube.shared.ui.history.WatchHistoryScreen
import com.github.libretube.shared.ui.history.WatchHistorySource
import com.github.libretube.shared.ui.library.LibraryActions
import com.github.libretube.shared.ui.library.LibraryContent
import com.github.libretube.shared.ui.library.LibraryController
import com.github.libretube.shared.ui.library.LibraryHost
import com.github.libretube.shared.ui.library.LibraryScreen
import com.github.libretube.shared.ui.library.LibrarySource
import com.github.libretube.shared.ui.library.LibraryState
import com.github.libretube.shared.ui.library.PlaylistOrder
import com.github.libretube.shared.ui.navigation.TabBar
import com.github.libretube.shared.ui.navigation.TubikScaffold
import com.github.libretube.shared.ui.navigation.TubikTab
import com.github.libretube.shared.ui.theme.TubikTheme
import java.util.Locale
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.job
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Rule
import org.junit.Test

class BrowseScreensTest {
    @get:Rule val compose = createComposeRule()

    private val fixture = BrowseFixture()
    private val scope = CoroutineScope(Job())
    private val events = mutableListOf<String>()
    private val library =
        LibraryController(
            scope,
            LibrarySource(fixture.userData, fixture.series),
            InMemorySettingsStore(),
        ) {
            fixture.accessControl.policy.allowlistEnabled
        }
    private val history =
        WatchHistoryController(
            scope,
            WatchHistorySource(
                fixture.userData,
                fixture.accessControl,
                { ids -> ids.map { false } },
                { fixture.database.watchPositionDao().deleteAll() },
            ),
            InMemorySettingsStore(),
        )

    private inner class FakeLibraryHost(
        override val showsWatchHistory: Boolean = true,
        override val showsDownloads: Boolean = true,
    ) : LibraryHost {
        override fun openWatchHistory() = record("history")

        override fun openDownloads() = record("downloads")

        override fun openPlaylist(playlist: Playlists) = record("open ${playlist.name}")

        override fun openSeries(series: Series) = record("open ${series.playlistName}")

        override fun showPlaylistOptions(playlist: Playlists) = record("options ${playlist.name}")

        override fun showSeriesOptions(series: Series) = record("options ${series.playlistName}")

        override fun createPlaylist() = record("create")
    }

    private val historyHost =
        object : WatchHistoryHost {
            override fun open(row: HistoryRow) = record("open ${row.videoId}")

            override fun openChannel(row: HistoryRow) = record("channel ${row.videoId}")

            override fun showOptions(row: HistoryRow) = record("options ${row.videoId}")

            override fun playAll(rows: List<HistoryRow>) = record("play ${rows.map { it.videoId }}")

            override fun formatDate(epochMillis: Long) = "date"
        }

    private fun record(event: String) {
        events += event
    }

    @Before fun setUp() = Locale.setDefault(Locale.ENGLISH)

    @After fun tearDown() = fixture.close()

    private fun settle() = runBlocking { scope.coroutineContext.job.children.forEach { it.join() } }

    private fun show(content: @Composable () -> Unit) = compose.setContent {
        TubikTheme(darkTheme = false, content = content)
    }

    private fun showLibrary(host: LibraryHost = FakeLibraryHost()) {
        library.reload()
        settle()
        show { LibraryScreen(library, host, BrowseLayout()) }
    }

    private fun scrollTo(text: String) {
        compose.onNode(hasScrollAction()).performScrollToNode(hasText(text))
        compose.onNodeWithText(text).assertIsDisplayed()
    }

    @Test
    fun `rows open and show the options of what they are about`() {
        fixture.addPlaylist("mine")
        fixture.addSeries("s", AllowedChannel)
        showLibrary()
        compose.onNodeWithText("mine").performClick()
        compose.onNodeWithText("mine").performTouchInput { longClick() }
        scrollTo("Series s")
        compose.onNodeWithText("Series s").performClick()
        compose.onNodeWithText("Series s").performTouchInput { longClick() }
        compose.onNodeWithText("Watch history").performClick()
        compose.onNodeWithText("Downloads").performClick()
        compose.onNodeWithContentDescription("Create playlist").performClick()
        assertEquals(
            listOf(
                "open mine",
                "options mine",
                "open Series s",
                "options Series s",
                "history",
                "downloads",
                "create",
            ),
            events,
        )
    }

    @Test
    fun `shortcuts that don't apply are hidden`() {
        showLibrary(FakeLibraryHost(showsWatchHistory = false, showsDownloads = false))
        compose.onNodeWithText("Watch history").assertDoesNotExist()
        compose.onNodeWithText("Downloads").assertDoesNotExist()
    }

    @Test
    fun `an empty library explains Series`() {
        showLibrary()
        compose.onNodeWithText("No playlists yet").assertIsDisplayed()
        compose
            .onNodeWithText("open a playlist and tap Follow", substring = true)
            .assertIsDisplayed()
    }

    @Test
    fun `the Allowlist hides Series on screen`() {
        fixture.addSeries("bad", BlockedChannel)
        fixture.storage.allowlistEnabled = true
        showLibrary()
        compose.onNodeWithText("Series bad").assertDoesNotExist()
    }

    @Test
    fun `the order is chosen from a menu that closes`() {
        fixture.addPlaylist("mine")
        showLibrary()
        compose.onNodeWithText("Oldest").performClick()
        compose.waitForIdle()
        compose.onNodeWithText("Newest").performClick()
        compose.waitForIdle()
        settle()
        compose.waitForIdle()
        compose.onNodeWithText("Newest").assertIsDisplayed()
        compose.onNodeWithText("Alphabetic").assertDoesNotExist()
    }

    @Test
    fun `a library that can't be loaded offers another try`() {
        val actions = LibraryActions({ record("reload") }, {}, {})
        val state = LibraryState(isLoading = false, failed = true)
        show {
            LibraryContent(state, PlaylistOrder.OLDEST, FakeLibraryHost(), BrowseLayout(), actions)
        }
        compose.onNodeWithText("No playlists yet").assertDoesNotExist()
        compose.onNodeWithText("Retry").performClick()
        assertEquals(listOf("reload"), events)
    }

    @Test
    fun `an empty feed says whether it failed or has no videos`() {
        var state by
            mutableStateOf(
                FeedState(
                    FeedRows(),
                    FeedChoices(),
                    FeedGroups(emptyList()),
                    FeedLoading(hasFailed = true),
                ),
            )
        show { FeedContent(state, feedHost, BrowseLayout(), FeedActions({}, {}, {})) }
        compose.onNodeWithText("No videos to show").assertDoesNotExist()
        compose.onNodeWithText("Retry").performClick()
        assertEquals(listOf("refresh"), events)
        state = state.copy(shown = FeedRows(isLoaded = true), loading = FeedLoading())
        compose.onNodeWithText("No videos to show").assertIsDisplayed()
        state = state.copy(choices = FeedChoices(episodes = true))
        compose.onNodeWithText("No unwatched episodes", substring = true).assertIsDisplayed()
    }

    private fun showHistory() {
        history.onShown()
        settle()
        show { WatchHistoryScreen(history, historyHost, BrowseLayout()) }
    }

    @Test
    fun `history rows act on their video`() {
        fixture.addHistory("video", AllowedChannel)
        showHistory()
        compose.onNodeWithText("video").performClick()
        compose.onNodeWithText("video").performTouchInput { longClick() }
        compose.onNodeWithContentDescription("Play all").performClick()
        assertEquals(listOf("open video", "options video", "play [video]"), events)
    }

    @Test
    fun `swiping removes a history row`() {
        fixture.addHistory("video", AllowedChannel)
        fixture.addHistory("other", AllowedChannel)
        showHistory()
        compose.onNodeWithText("video").performTouchInput { swipeLeft(startX = 900f, endX = -900f) }
        compose.waitForIdle()
        settle()
        compose.waitForIdle()
        assertEquals(listOf("other"), history.rows.map { it.videoId })
    }

    @Test
    fun `all pages are loaded while the list is too short to scroll`() {
        repeat(21) { fixture.addHistory("v$it", AllowedChannel) }
        showHistory()
        repeat(3) {
            settle()
            compose.waitForIdle()
        }
        assertEquals(21, history.rows.size)
    }

    @Test
    fun `clearing asks first and clears positions only when ticked`() {
        fixture.addHistory("video", AllowedChannel)
        showHistory()
        compose.onNodeWithContentDescription("Clear history").performClick()
        compose.onNodeWithText("Cancel").performClick()
        assertEquals(1, history.rows.size)

        compose.onNodeWithContentDescription("Clear history").performClick()
        compose.onNodeWithText("Also clear watch positions").performClick()
        compose.onNodeWithText("OK").performClick()
        settle()
        compose.waitForIdle()
        compose.onNodeWithText("No history yet.").assertIsDisplayed()
    }

    @Test
    fun `the chips reflect the selected status`() {
        showHistory()
        compose.onNodeWithText("Finished").performClick()
        settle()
        compose.waitForIdle()
        compose.onNodeWithText("Continue watching").assertIsSelected()
        compose.onNodeWithText("Finished").assertIsNotSelected()
    }

    @Test
    fun `the scaffold offers exactly the app's tabs and no Trending`() {
        show {
            TubikScaffold(TabBar(TubikTab.entries, null) { record(it.name) }) { Text("content") }
        }
        TubikTab.entries.forEach { tab ->
            val title = if (tab == TubikTab.SEARCH) "Search" else tab.name
            compose.onNodeWithText(title, ignoreCase = true).performClick()
        }
        assertEquals(listOf("SEARCH", "SUBSCRIPTIONS", "LIBRARY", "DOWNLOADS"), events)
        compose.onNodeWithText("Trending", ignoreCase = true).assertDoesNotExist()
    }

    @Test
    fun `every option has its own title`() {
        val playlist = PlaylistOption.entries.map { it.toSheetItem {}.title }
        val video = VideoOption.entries.map { it.toSheetItem {}.title }
        assertEquals(playlist.size, playlist.distinct().size)
        assertEquals(video.size, video.distinct().size)
    }

    private val feed =
        FeedController(
            scope,
            FeedSource(fixture.userData, fixture.accessControl, fixture.watchState),
            InMemorySettingsStore(),
        )

    private val feedHost =
        object : FeedHost {
            override fun open(item: StreamItem) = record("open ${item.url}")

            override fun listen(item: StreamItem) = record("listen ${item.url}")

            override fun openChannel(item: StreamItem) = record("channel ${item.url}")

            override fun showOptions(item: StreamItem) = record("options ${item.url}")

            override fun showSubscriptions() = record("subscriptions")

            override fun editGroups() = record("groups")

            override fun playGroup(group: Int) = record("group $group")

            override fun refresh() = record("refresh")

            override fun details(item: StreamItem) = "details"

            override suspend fun label(videoId: String) = VideoLabelKind.SPONSOR
        }

    private fun showFeed(vararg ids: String, episodes: Boolean = false) {
        feed.change(feed.choices.copy(episodes = episodes))
        feed.onFeed(ids.map { StreamItem(it, title = it, uploaded = 1, duration = 9) }, 0)
        settleFeed()
        show { FeedScreen(feed, FeedLoading(), feedHost, BrowseLayout()) }
    }

    private fun settleFeed() {
        repeat(3) { settle() }
    }

    @Test
    fun `feed cards open their video, its options and show its label`() {
        showFeed("a")
        compose.onNodeWithText("a").performClick()
        compose.onNodeWithText("a").performTouchInput { longClick() }
        compose.onNodeWithContentDescription("Sponsor", useUnmergedTree = true).assertExists()
        compose.onNodeWithText("Subscriptions").performClick()
        compose.onNodeWithContentDescription("Channel groups").performClick()
        compose.onNodeWithText("All").performTouchInput { longClick() }
        assertEquals(
            listOf("open a", "options a", "subscriptions", "groups", "group -1"),
            events,
        )
    }

    @Test
    fun `an episode opens, can be listened to and has options`() {
        showFeed("a", episodes = true)
        compose.onNodeWithText("a").performClick()
        compose.onNodeWithContentDescription("Listen").performClick()
        compose.onNodeWithText("a").performTouchInput { longClick() }
        assertEquals(listOf("open a", "listen a", "options a"), events)
    }

    @Test
    fun `a swiped episode is visible again after Undo`() {
        showFeed("a", "b", episodes = true)
        compose.onNodeWithText("a").performTouchInput { swipeLeft(startX = 900f, endX = -900f) }
        compose.waitForIdle()
        settleFeed()
        compose.waitUntil { feed.undoable != null }
        compose.onNodeWithText("a").assertDoesNotExist()

        compose.onNodeWithText("Undo").performClick()
        compose.waitUntil { feed.undoable == null }
        settleFeed()
        compose.waitForIdle()
        compose.onNodeWithText("a").assertIsDisplayed()
    }

    @Test
    fun `switching to Episodes hides the filters and offers Series only`() {
        showFeed("a")
        compose.onNodeWithContentDescription("Filter").assertIsDisplayed()
        compose.onNodeWithText("Series only").assertDoesNotExist()
        compose.onNodeWithText("Episodes").performClick()
        settleFeed()
        compose.waitForIdle()
        compose.onNodeWithContentDescription("Filter").assertDoesNotExist()
        compose.onNodeWithText("Series only").performClick()
        settleFeed()
        compose.waitForIdle()
        compose.onNodeWithText("No unwatched episodes").assertIsDisplayed()
    }

    @Test
    fun `filters and the order apply while their sheet stays open`() {
        showFeed("a")
        compose.onNodeWithContentDescription("Filter").performClick()
        compose.waitForIdle()
        compose.onNodeWithText("Most views").performClick()
        compose.onNodeWithText("Hide already watched videos").performClick()
        compose.onNodeWithText("Livestreams").performClick()
        compose.waitForIdle()
        assertEquals(FeedSort.MOST_VIEWS, feed.choices.sort)
        assertEquals(true, feed.choices.hideWatched)
        assertEquals(false, ContentFilter.LIVESTREAMS in feed.choices.content)
        compose.onNodeWithText("Show upcoming videos").assertExists()
    }
}
