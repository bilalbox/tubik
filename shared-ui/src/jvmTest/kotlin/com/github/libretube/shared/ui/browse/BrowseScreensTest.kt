package com.github.libretube.shared.ui.browse

import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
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
import com.github.libretube.data.settings.InMemorySettingsStore
import com.github.libretube.db.obj.Series
import com.github.libretube.shared.ui.history.HistoryRow
import com.github.libretube.shared.ui.history.WatchHistoryController
import com.github.libretube.shared.ui.history.WatchHistoryHost
import com.github.libretube.shared.ui.history.WatchHistoryScreen
import com.github.libretube.shared.ui.history.WatchHistorySource
import com.github.libretube.shared.ui.library.LibraryController
import com.github.libretube.shared.ui.library.LibraryHost
import com.github.libretube.shared.ui.library.LibraryScreen
import com.github.libretube.shared.ui.library.LibrarySource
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
            { fixture.accessControl.policy.allowlistEnabled },
        )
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
        compose.onNodeWithText("Nothing here.").assertIsDisplayed()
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
    fun `the order is chosen from a sheet that closes`() {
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
        show { TubikScaffold(TubikTab.entries, null, { record(it.name) }) { Text("content") } }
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
}
