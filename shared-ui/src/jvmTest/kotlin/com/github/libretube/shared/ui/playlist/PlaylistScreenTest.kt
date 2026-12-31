package com.github.libretube.shared.ui.playlist

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeLeft
import com.github.libretube.api.obj.Playlist
import com.github.libretube.api.obj.StreamItem
import com.github.libretube.db.obj.Series
import com.github.libretube.enums.PlaylistType
import com.github.libretube.shared.ui.browse.BrowseLayout
import com.github.libretube.shared.ui.browse.video
import com.github.libretube.shared.ui.theme.TubikTheme
import java.util.Locale
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Before
import org.junit.Rule
import org.junit.Test

class PlaylistScreenTest {
    @get:Rule val compose = createComposeRule()

    private val events = mutableListOf<String>()
    private val host =
        object : PlaylistHost {
            override fun play(row: PlaylistRow?) = record("play ${row?.videoId}")

            override fun shuffle() = record("shuffle")

            override fun openChannel(url: String) = record("channel $url")

            override fun showOptions(row: PlaylistRow) = record("options ${row.videoId}")

            override fun showPlaylistOptions() = record("playlist options")

            override fun copy(text: String) = record("copy $text")

            override fun openLink(url: String) = record("link $url")

            override fun details(item: StreamItem) = "details"

            override fun plainText(html: String) = html
        }
    private val actions =
        PlaylistUiActions(
            { record("follow") },
            { record("order $it") },
            { record("sort $it") },
            { record("remove ${it.videoId}") },
            { record("retry") },
        )
    private val public =
        PlaylistState(
            PlaylistType.PUBLIC,
            Playlist("Name", "Text", uploader = "Owner", uploaderUrl = "UC", videos = 7),
            isOwnerAllowed = true,
            rows = listOf(PlaylistRow(0, video("a"))),
            canFollow = true,
        )
    private val own = public.copy(type = PlaylistType.PRIVATE, playlist = Playlist("Mine"))

    private fun record(event: String) {
        events += event
    }

    @Before fun setUp() = Locale.setDefault(Locale.ENGLISH)

    private fun show(state: PlaylistState) = compose.setContent {
        TubikTheme(darkTheme = false) {
            PlaylistContent(state, host, BrowseLayout(), actions)
        }
    }

    private fun click(text: String) = compose.onNodeWithText(text).performClick()

    @Test
    fun `a playlist and its videos lead where they should`() {
        show(public)
        click("Play all")
        click("Follow")
        click("Owner • 7 videos")
        click("Title a")
        compose.onNodeWithText("Title a").performTouchInput { longClick() }
        compose.onNodeWithContentDescription("Options").performClick()
        compose.onNodeWithText("Name").performTouchInput { longClick() }
        assertEquals(
            listOf(
                "play null",
                "follow",
                "channel UC",
                "play a",
                "options a",
                "playlist options",
                "copy Name",
            ),
            events,
        )
    }

    @Test
    fun `a Series can be unfollowed and ordered`() {
        show(public.copy(series = Series("PL")))
        click("Following")
        click("Playlist order")
        click("Newest first")
        assertEquals(listOf("follow", "order NEWEST_FIRST"), events)
    }

    @Test
    fun `playlists of channels that aren't allowed have no name and can't be followed`() {
        show(public.copy(isOwnerAllowed = false, canFollow = false))
        listOf("Name", "Text", "Owner • 7 videos", "Follow").forEach {
            compose.onNodeWithText(it).assertDoesNotExist()
        }
        compose.onNodeWithText("Title a").assertIsDisplayed()
    }

    @Test
    fun `the user's playlist can be shuffled, sorted and changed`() {
        show(own)
        click("Shuffle")
        click("Oldest")
        click("Alphabetic")
        compose.onNodeWithText("Follow").assertDoesNotExist()
        compose.onNodeWithText("Title a").performTouchInput { swipeLeft() }
        compose.waitForIdle()
        assertEquals(listOf("shuffle", "sort ALPHABETIC", "remove a"), events)
    }

    @Test
    fun `public playlists can't be swiped`() {
        show(public)
        compose.onNodeWithText("Title a").performTouchInput { swipeLeft() }
        compose.waitForIdle()
        assertFalse("remove a" in events)
    }

    @Test
    fun `an empty playlist says so and can't be played`() {
        show(own.copy(rows = emptyList()))
        compose.onNodeWithText("No videos in this playlist yet").assertIsDisplayed()
        compose.onNodeWithText("Play all").assertDoesNotExist()
        compose.onNodeWithText("Shuffle").assertDoesNotExist()
    }

    @Test
    fun `a failure can be retried`() {
        show(PlaylistState(PlaylistType.PUBLIC, hasFailed = true))
        click("Retry")
        assertEquals(listOf("retry"), events)
    }
}
