package com.github.libretube.shared.ui.playlist

import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isSelectable
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextClearance
import androidx.compose.ui.test.performTextInput
import com.github.libretube.api.obj.Playlists
import com.github.libretube.api.obj.StreamItem
import com.github.libretube.enums.ImportFormat
import com.github.libretube.shared.ui.browse.BrowseFixture
import com.github.libretube.shared.ui.browse.uiScope
import java.util.Collections
import java.util.Locale
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Rule
import org.junit.Test

class PlaylistDialogsTest {
    @get:Rule val compose = createComposeRule()

    private val fixture = BrowseFixture()
    // the dialog's host and the editor's scope, which has its own thread, both record here
    private val events = Collections.synchronizedList(mutableListOf<String>())
    private var shown: PlaylistDialog? = null
    private var loads = 0
    private val store =
        object : PlaylistStore {
            override suspend fun playlists() =
                listOf(Playlists(id = "1", name = "One"), Playlists(id = "2", name = "Two")).also {
                    loads++
                }

            override suspend fun create(name: String) = "3".also { events += "create $name" }

            override suspend fun clone(id: String) = "4".also { events += "clone $id" }

            override suspend fun rename(id: String, name: String) =
                true.also { events += "rename $id $name" }

            override suspend fun describe(id: String, description: String) =
                true.also { events += "describe $id $description" }

            override suspend fun delete(id: String) = true.also { events += "delete $id" }

            override suspend fun add(id: String, videos: List<StreamItem>) {
                events += "add ${videos.map { it.url }} to $id"
            }

            override suspend fun import(name: String, videoIds: List<String>) {
                events += "import $name $videoIds"
            }
        }
    private val editor =
        PlaylistEditor(
            uiScope(),
            store,
            fixture.accessControl,
            object : PlaylistEditHost {
                override fun tell(notice: PlaylistNotice) = Unit

                override fun tell(error: String) = Unit

                override fun tellAdded(playlistName: String) = Unit

                override fun onChanged(change: PlaylistChange) = Unit
            },
        )
    private val host =
        object : PlaylistDialogHost {
            override fun show(dialog: PlaylistDialog?) {
                shown = dialog
                events += "show ${dialog?.javaClass?.simpleName}"
            }

            override fun export(
                id: String,
                name: String,
                format: ImportFormat,
                includesTime: Boolean,
            ) {
                events += "export $id $name $format $includesTime"
            }

            override val includesTime = true
        }

    @Before fun setUp() = Locale.setDefault(Locale.ENGLISH)

    @After fun tearDown() = fixture.close()

    private fun show(dialog: PlaylistDialog) {
        shown = dialog
        compose.setContent { shown?.let { PlaylistDialogContent(it, editor, host) } }
        compose.waitForIdle()
    }

    private fun click(text: String) {
        compose.onNodeWithText(text, ignoreCase = true).performClick()
        compose.waitForIdle()
        Thread.sleep(100)
        compose.waitForIdle()
    }

    /**
     * The editor finishes on its own thread while the dialog closes, in either order: waits until
     * there are as many events as [expected] and compares them in any order.
     */
    private fun assertEventsInAnyOrder(vararg expected: String) {
        val deadline = System.nanoTime() + EVENT_TIMEOUT_NS
        while (events.size < expected.size && System.nanoTime() < deadline) Thread.sleep(10)
        assertEquals(expected.sorted(), synchronized(events) { events.sorted() })
    }

    private fun type(text: String) {
        val field = compose.onNode(hasSetTextAction())
        field.performTextClearance()
        field.performTextInput(text)
    }

    @Test
    fun `an empty name is told and keeps the dialog open`() {
        show(PlaylistDialog.Rename("1", "One"))
        type("")
        click("OK")
        compose.onNodeWithText("The playlist name can't be empty").assertExists()
        assertEquals(PlaylistDialog.Rename("1", "One"), shown)
        type("Uno")
        click("OK")
        assertNull(shown)
        assertEventsInAnyOrder("show null", "rename 1 Uno")
    }

    @Test
    fun `a playlist is deleted only if that is confirmed`() {
        show(PlaylistDialog.Delete("1"))
        click("Cancel")
        assertEquals(listOf("show null"), events)
        show(PlaylistDialog.Delete("1"))
        click("OK")
        assertEventsInAnyOrder("show null", "show null", "delete 1")
    }

    @Test
    fun `a playlist created while adding is added to`() {
        val video = StreamItem(url = "v1")
        show(PlaylistDialog.Create(then = PlaylistDialog.AddTo(video)))
        type("Three")
        compose
            .onNode(hasText("Create new playlist") and hasClickAction() and !isSelectable())
            .performClick()
        compose.waitForIdle()
        Thread.sleep(100)
        assertEquals(PlaylistDialog.AddTo(video), shown)
        assertEquals("3", editor.selected)
    }

    private fun cloneButton() =
        compose.onNode(hasText("Clone playlist") and hasClickAction() and !isSelectable())

    private fun addButton() = compose.onNode(hasText("Add to playlist") and hasClickAction())

    @Test
    fun `a playlist is cloned from its link`() {
        show(PlaylistDialog.Create())
        compose.onNode(hasText("Clone playlist") and isSelectable()).performClick()
        type("planets")
        cloneButton().performClick()
        compose.onNodeWithText("Please enter a URL that works").assertExists()
        type("https://www.youtube.com/playlist?list=PL1")
        cloneButton().performClick()
        compose.waitForIdle()
        Thread.sleep(100)
        assertEventsInAnyOrder("show null", "clone PL1")
    }

    @Test
    fun `the chosen playlist is added to`() {
        show(PlaylistDialog.AddTo(StreamItem(url = "v1")))
        Thread.sleep(100)
        compose.waitForIdle()
        click("Two")
        click("One")
        click("Two")
        assertEquals(1, loads)
        addButton().assertIsEnabled().performClick()
        Thread.sleep(100)
        assertEquals(setOf("show null", "add [v1] to 2"), events.toSet())
    }

    @Test
    fun `nothing can be added before there are playlists`() {
        val empty =
            PlaylistEditor(
                uiScope(),
                object : PlaylistStore by store {
                    override suspend fun playlists() = emptyList<Playlists>()
                },
                fixture.accessControl,
                object : PlaylistEditHost {
                    override fun tell(notice: PlaylistNotice) = Unit

                    override fun tell(error: String) = Unit

                    override fun tellAdded(playlistName: String) = Unit

                    override fun onChanged(change: PlaylistChange) = Unit
                },
            )
        compose.setContent { PlaylistDialogContent(PlaylistDialog.AddTo(null), empty, host) }
        Thread.sleep(100)
        compose.waitForIdle()
        addButton().assertIsNotEnabled()
    }

    @Test
    fun `a temporary playlist is imported with its name and videos`() {
        show(PlaylistDialog.ImportTemporary("Mix", listOf("a", "b")))
        compose.onNodeWithText("named 'Mix'", substring = true).assertExists()
        click("OK")
        Thread.sleep(100)
        assertEventsInAnyOrder("show null", "import Mix [a, b]")
    }

    @Test
    fun `a playlist is exported in the chosen format`() {
        show(PlaylistDialog.Export("1", "One"))
        click("FreeTube")
        click("Include timestamp in filename")
        click("OK")
        assertEquals(listOf("show null", "export 1 One FREETUBE false"), events)
    }

    private companion object {
        const val EVENT_TIMEOUT_NS = 2_000_000_000L
    }
}
