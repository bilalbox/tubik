package com.github.libretube.desktop

import com.github.libretube.api.obj.Playlist
import com.github.libretube.api.obj.Playlists
import com.github.libretube.api.obj.StreamItem
import com.github.libretube.constants.PreferenceKeys
import com.github.libretube.data.settings.InMemorySettingsStore
import com.github.libretube.enums.ImportFormat
import com.github.libretube.shared.ui.app.PlaylistEdit
import com.github.libretube.shared.ui.playlist.PlaylistChange
import com.github.libretube.shared.ui.playlist.PlaylistDialog
import com.github.libretube.shared.ui.playlist.PlaylistStore
import com.github.libretube.util.AccessControl
import com.github.libretube.util.InMemoryAccessControlStorage
import java.io.File
import java.nio.file.Files
import java.time.LocalDateTime
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest

@OptIn(ExperimentalCoroutinesApi::class)
class DesktopPlaylistDialogsTest {
    private val settings = InMemorySettingsStore()
    private val notices = mutableListOf<String>()
    private val edits = mutableListOf<PlaylistEdit>()
    private val store = FakeStore()

    private fun TestScope.dialogs(
        chooseFile: (String) -> File? = { null },
        loadPlaylist: suspend (String) -> Playlist = { Playlist() },
    ): DesktopPlaylistDialogs {
        val dispatcher = UnconfinedTestDispatcher(testScheduler)
        return DesktopPlaylistDialogs(
            CoroutineScope(dispatcher),
            dispatcher,
            settings,
            DesktopOutside { notices += it },
            onEdited = { edits += it },
            store = store,
            chooseFile = chooseFile,
            loadPlaylist = loadPlaylist,
            accessControl = AccessControl(InMemoryAccessControlStorage()),
        )
    }

    @Test
    fun `changes are told as Android tells them to the page shown`() {
        assertEquals(
            PlaylistEdit("p1", false, null, null),
            PlaylistChange.Created("p1").toPlaylistEdit(),
        )
        assertEquals(
            PlaylistEdit(null, false, "New", null),
            PlaylistChange.Renamed("New").toPlaylistEdit(),
        )
        assertEquals(
            PlaylistEdit(null, false, null, "D"),
            PlaylistChange.Described("D").toPlaylistEdit(),
        )
        assertEquals(
            PlaylistEdit("p1", true, null, null),
            PlaylistChange.Deleted("p1").toPlaylistEdit(),
        )
    }

    @Test
    fun `renaming writes the store and tells the shown page`() = runTest {
        dialogs().editor.rename("p1", old = "Old", new = "New")

        assertEquals(listOf("p1" to "New"), store.renamed)
        assertEquals(listOf(PlaylistEdit(null, false, "New", null)), edits)
        assertEquals(listOf("Done"), notices)
    }

    @Test
    fun `cloning a shown playlist adds a copy and tells the library`() = runTest {
        dialogs().clone("PLabc")

        assertEquals(listOf("PLabc"), store.cloned)
        assertEquals(listOf(PlaylistEdit("copy-of-PLabc", false, null, null)), edits)
        assertEquals(listOf("Playlist cloned"), notices)
    }

    @Test
    fun `showing and closing a dialog is what is drawn`() = runTest {
        val dialogs = dialogs()
        dialogs.show(PlaylistDialog.Delete("p1"))
        assertEquals(PlaylistDialog.Delete("p1"), dialogs.dialog)

        dialogs.show(null)
        assertNull(dialogs.dialog)
    }

    @Test
    fun `exporting writes the chosen file and remembers the timestamp choice`() = runTest {
        val dir = Files.createTempDirectory("tubik-export").toFile()
        var suggested: String? = null
        val video = StreamItem(url = "/watch?v=abc")
        val dialogs =
            dialogs(
                chooseFile = { name ->
                    suggested = name
                    File(dir, "out.txt")
                },
                loadPlaylist = { Playlist(name = "Mix", relatedStreams = listOf(video)) },
            )

        dialogs.export("p1", "Mix", ImportFormat.URLSORIDS, includesTime = false)

        assertEquals("urlsorids-Mix.txt", suggested)
        assertTrue(File(dir, "out.txt").readText().contains("watch?v=abc"))
        assertEquals(listOf("Exported to out.txt"), notices)
        assertEquals(
            false,
            settings.getBoolean(PreferenceKeys.INCLUDE_TIMESTAMP_IN_BACKUP_FILENAME, true),
        )
        dir.deleteRecursively()
    }

    @Test
    fun `cancelling the file choice exports nothing`() = runTest {
        var loads = 0
        dialogs(
                loadPlaylist = {
                    loads++
                    Playlist()
                },
            )
            .export("p1", "Mix", ImportFormat.PIPED, includesTime = true)

        assertEquals(0, loads)
        assertTrue(notices.isEmpty())
        assertTrue(settings.getBoolean(PreferenceKeys.INCLUDE_TIMESTAMP_IN_BACKUP_FILENAME, false))
    }

    @Test
    fun `export file names carry the timestamp only when asked`() {
        val now = LocalDateTime.of(2026, 12, 4, 9, 5, 7)
        assertEquals("piped-Mix.json", exportFileName(ImportFormat.PIPED, "Mix", false, now))
        assertEquals(
            "freetube-Mix-2026-12-04-09_05_07.db",
            exportFileName(ImportFormat.FREETUBE, "Mix", true, now),
        )
    }

    private class FakeStore : PlaylistStore {
        val renamed = mutableListOf<Pair<String, String>>()
        val cloned = mutableListOf<String>()

        override suspend fun playlists() = emptyList<Playlists>()

        override suspend fun create(name: String) = "new-$name"

        override suspend fun clone(id: String): String {
            cloned += id
            return "copy-of-$id"
        }

        override suspend fun rename(id: String, name: String): Boolean {
            renamed += id to name
            return true
        }

        override suspend fun describe(id: String, description: String) = true

        override suspend fun delete(id: String) = true

        override suspend fun add(id: String, videos: List<StreamItem>) = Unit

        override suspend fun import(name: String, videoIds: List<String>) = Unit
    }
}
