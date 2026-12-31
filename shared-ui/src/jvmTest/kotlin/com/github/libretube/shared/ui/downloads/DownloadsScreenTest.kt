package com.github.libretube.shared.ui.downloads

import androidx.compose.foundation.layout.requiredWidth
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeLeft
import androidx.compose.ui.unit.dp
import com.github.libretube.db.obj.Download
import com.github.libretube.db.obj.DownloadItem
import com.github.libretube.db.obj.DownloadWithItems
import com.github.libretube.enums.FileType
import com.github.libretube.shared.ui.browse.BrowseLayout
import com.github.libretube.shared.ui.browse.ConfirmDialog
import com.github.libretube.shared.ui.theme.TubikTheme
import java.util.Locale
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Rule
import org.junit.Test

class DownloadsScreenTest {
    @get:Rule val compose = createComposeRule()

    private val events = mutableListOf<String>()
    private val host =
        object : DownloadsHost {
            override fun play(row: DownloadRow, state: DownloadsState) = record("play ${row.id}")

            override fun shuffle(state: DownloadsState) = record("shuffle")

            override fun showOptions(
                row: DownloadRow,
                state: DownloadsState,
                onDelete: () -> Unit,
            ) = record("options ${row.id}")

            override fun details(download: Download) = "date"

            override fun formatSize(bytes: Long) = "$bytes B"
        }
    private val actions =
        DownloadsActions(
            { record("tab $it") },
            DownloadsOrder({ record("sort $it") }, { record("newest $it") }),
            { record("open ${it.id}") },
            DownloadsResume({ record("toggle ${it.id}") }, { record("resume") }),
            { record("retry") },
        ) {
            record("delete $it".take(14))
        }

    private fun row(id: String, bytes: Long) =
        DownloadRow(
            DownloadWithItems(
                Download(id, "Title $id", uploader = "Uploader", duration = 65),
                listOf(
                    DownloadItem(
                        id.hashCode(),
                        FileType.VIDEO,
                        id,
                        id,
                        id,
                        downloadSize = 100,
                    ),
                ),
            ),
            mapOf(id.hashCode() to bytes),
        )

    private val state = DownloadsState(rows = listOf(row("a", 100)), isLoading = false)

    private fun record(event: String) {
        events += event
    }

    @Before fun setUp() = Locale.setDefault(Locale.ENGLISH)

    private fun show(state: DownloadsState, width: Int = 800) = compose.setContent {
        TubikTheme(darkTheme = false) {
            DownloadsContent(state, host, BrowseLayout(), actions, Modifier.requiredWidth(width.dp))
        }
    }

    private fun click(text: String) = compose.onNodeWithText(text).performClick()

    @Test
    fun `compact shuffle has an accessible icon and acts once`() {
        show(state, width = 360)
        compose.onNodeWithText("Shuffle").assertDoesNotExist()
        compose.onNodeWithContentDescription("Shuffle").performClick()
        assertEquals(listOf("shuffle"), events)
    }

    @Test
    fun `downloads lead where they should`() {
        show(state)
        compose.onNodeWithText("100 B").assertIsDisplayed()
        click("Title a")
        compose.onNodeWithText("Title a").performTouchInput { longClick() }
        compose.onNodeWithContentDescription("Shuffle").assertDoesNotExist()
        compose.onNodeWithText("All downloads will be deleted!").assertIsDisplayed()
        click("Shuffle")
        click("Audio")
        click("Newest")
        click("Size")
        assertEquals(
            listOf("play a", "options a", "shuffle", "tab AUDIO", "sort SIZE"),
            events,
        )
    }

    @Test
    fun `swiping only asks, and the row comes back`() {
        show(state)
        repeat(2) {
            compose.onNodeWithText("Uploader").performTouchInput {
                swipeLeft(right, left - 600f, 200)
            }
            compose.waitForIdle()
        }
        compose.onNodeWithText("Title a").assertIsDisplayed()
        assertEquals(List(2) { "delete Video(r" }, events)
    }

    @Test
    fun `unfinished downloads show how far they are`() {
        show(state.copy(rows = listOf(row("a", 40))))
        compose.onNodeWithText("40 B / 100 B").assertIsDisplayed()
        compose.onNodeWithContentDescription("Resume").performClick()
        click("Resume Downloads")
        assertEquals(listOf("toggle a", "resume"), events)
    }

    @Test
    fun `a running download can be paused`() {
        show(state.copy(rows = listOf(row("a", 40)), active = setOf("a".hashCode())))
        compose.onNodeWithContentDescription("Pause").performClick()
        compose.onNodeWithText("Resume Downloads").assertDoesNotExist()
        assertEquals(listOf("toggle a"), events)
    }

    @Test
    fun `playlists can be opened and deleted`() {
        val playlist = DownloadPlaylistRow("PL", "Playlist", "About", null, setOf("a"))
        show(state.copy(tab = DownloadTab.PLAYLIST, playlists = listOf(playlist)))
        compose.onNodeWithText("Shuffle").assertDoesNotExist()
        click("Playlist")
        compose.onNodeWithText("Playlist").performTouchInput { longClick() }
        compose.onNodeWithContentDescription("Shuffle").assertDoesNotExist()
        assertEquals(listOf("open PL", "delete Playlis"), events)
    }

    @Test
    fun `nothing downloaded and failures are told apart`() {
        show(DownloadsState(isLoading = false))
        compose.onNodeWithText("Shuffle").assertDoesNotExist()
        compose.onNodeWithContentDescription("Shuffle").assertDoesNotExist()
        compose.onNodeWithText("No downloads yet").assertIsDisplayed()
    }

    @Test
    fun `a failure can be retried`() {
        show(DownloadsState(isLoading = false, hasFailed = true))
        click("Retry")
        assertEquals(listOf("retry"), events)
    }

    @Test
    fun `confirming passes on the choice, cancelling does nothing`() {
        compose.setContent {
            ConfirmDialog("Title", { record("confirm $it") }, { record("close") }, choice = "Too")
        }
        click("Cancel")
        click("Too")
        click("OK")
        assertEquals(listOf("close", "close", "confirm true"), events)
    }
}
