package com.github.libretube.shared.ui.playlist

import com.github.libretube.api.obj.StreamItem
import com.github.libretube.domain.PlaybackQueue
import com.github.libretube.repo.UserDataRepository
import com.github.libretube.shared.ui.browse.AllowedChannel
import com.github.libretube.shared.ui.browse.BlockedChannel
import com.github.libretube.shared.ui.browse.BrowseFixture
import com.github.libretube.shared.ui.browse.uiScope
import com.github.libretube.util.AccessControl
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancel
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** On the real repository and database, so that a change that is lost fails a test. */
class PlaylistEditorTest {
    private val fixture = BrowseFixture()
    private val scope = uiScope()
    private val told = mutableListOf<String>()
    private val changes = mutableListOf<PlaylistChange>()
    private var store: PlaylistStore = RepositoryStore(fixture.userData)
    private val editor by lazy {
        PlaylistEditor(
            scope,
            object : PlaylistStore by store {},
            fixture.accessControl,
            host,
        )
    }

    private val host =
        object : PlaylistEditHost {
            override fun tell(notice: PlaylistNotice) {
                told += notice.name
            }

            override fun tell(error: String) {
                told += "error $error"
            }

            override fun tellAdded(playlistName: String) {
                told += "added to $playlistName"
            }

            override fun onChanged(change: PlaylistChange) {
                changes += change
            }
        }

    private class RepositoryStore(private val repository: UserDataRepository) : PlaylistStore {
        override suspend fun playlists() = repository.getPlaylists()

        override suspend fun create(name: String) = repository.createPlaylist(name)

        override suspend fun clone(id: String) = repository.clonePlaylist(id)

        override suspend fun rename(id: String, name: String) = repository.renamePlaylist(id, name)

        override suspend fun describe(id: String, description: String) =
            repository.changePlaylistDescription(id, description)

        override suspend fun delete(id: String) = repository.deletePlaylist(id)

        override suspend fun add(id: String, videos: List<StreamItem>) {
            repository.addToPlaylist(id, *videos.toTypedArray())
        }

        override suspend fun import(name: String, videoIds: List<String>) = Unit
    }

    @After
    fun tearDown() {
        scope.cancel()
        PlaybackQueue.instance.replace(emptyList())
        fixture.close()
    }

    /** Until what was started is done. */
    private fun settle() = runBlocking {
        scope.coroutineContext[Job]!!.children.forEach { it.join() }
    }

    private fun names() = runBlocking { fixture.userData.getPlaylists().map { it.name } }

    private fun created(name: String): String {
        assertNull(editor.create(name))
        settle()
        return (changes.last() as PlaylistChange.Created).id
    }

    @Test
    fun `a playlist is created, renamed, described and deleted`() {
        val id = created("Planets")
        assertEquals(listOf("Planets"), names())
        assertNull(editor.rename(id, "Planets", "Moons"))
        settle()
        assertEquals(listOf("Moons"), names())
        assertNull(editor.describe(id, "", "About moons"))
        settle()
        assertEquals("About moons", runBlocking { fixture.userData.getPlaylist(id).description })
        editor.delete(id)
        settle()
        assertEquals(emptyList<String>(), names())
        assertEquals(
            listOf(
                PlaylistChange.Created(id),
                PlaylistChange.Renamed("Moons"),
                PlaylistChange.Described("About moons"),
                PlaylistChange.Deleted(id),
            ),
            changes,
        )
        assertEquals(listOf("CREATED", "SUCCESS", "SUCCESS", "SUCCESS"), told)
        assertEquals(id, editor.selected)
    }

    @Test
    fun `nothing empty is taken, and nothing unchanged is written`() {
        val id = created("Planets")
        changes.clear()
        assertEquals(PlaylistInputError.EMPTY_NAME, editor.create(""))
        assertEquals(PlaylistInputError.EMPTY_NAME, editor.rename(id, "Planets", ""))
        assertEquals(PlaylistInputError.EMPTY_DESCRIPTION, editor.describe(id, "a", ""))
        assertNull(editor.rename(id, "Planets", "Planets"))
        settle()
        assertEquals(listOf("Planets"), names())
        assertEquals(emptyList<PlaylistChange>(), changes)
        assertEquals(listOf("CREATED"), told)
    }

    @Test
    fun `only links to playlists can be cloned`() {
        listOf("", "planets", "https://a.example/watch?v=1", "https://a.example/playlist?list=")
            .forEach { assertEquals(it, PlaylistInputError.INVALID_URL, editor.clone(it)) }
        assertEquals(
            "PL1",
            PlaylistEditor.playlistIdOf("https://www.youtube.com/playlist?list=PL1&index=2"),
        )
    }

    @Test
    fun `a failure is told, and a failed rename changes nothing`() {
        store =
            object : PlaylistStore by RepositoryStore(fixture.userData) {
                override suspend fun rename(id: String, name: String): Boolean = error("no network")
            }
        val id = created("Planets")
        changes.clear()
        editor.rename(id, "Planets", "Moons")
        settle()
        assertEquals(listOf("Planets"), names())
        assertEquals(emptyList<PlaylistChange>(), changes)
        assertEquals(listOf("CREATED", "error no network"), told)
    }

    @Test
    fun `a rename the store refuses is told, and changes nothing`() {
        store =
            object : PlaylistStore by RepositoryStore(fixture.userData) {
                override suspend fun rename(id: String, name: String) = false
            }
        val id = created("Planets")
        changes.clear()
        editor.rename(id, "Planets", "Moons")
        settle()
        assertEquals(emptyList<PlaylistChange>(), changes)
        assertEquals(listOf("CREATED", "SERVER_ERROR"), told)
    }

    private fun video(id: String, channel: String) =
        StreamItem(url = "/watch?v=$id", title = id, uploaderUrl = "/channel/$channel")

    private fun videosOf(id: String) = runBlocking {
        fixture.database.localPlaylistsDao().getAll()
    }
        .first { it.playlist.id.toString() == id }
        .videos
        .map { it.videoId }

    @Test
    fun `a video, or the queue, is added`() {
        val id = created("Planets")
        editor.load()
        settle()
        val playlist = editor.playlists!!.single()
        editor.add(playlist, video("v1", AllowedChannel))
        settle()
        assertEquals(listOf("v1"), videosOf(id))
        PlaybackQueue.instance.replace(
            listOf(video("v2", AllowedChannel), video("v3", BlockedChannel)),
        )
        editor.add(playlist, null)
        settle()
        assertEquals(listOf("v1", "v2", "v3"), videosOf(id))
        assertTrue(told.containsAll(listOf("added to Planets")))
    }

    @Test
    fun `videos of the queue that the Allowlist hides are not added`() {
        fixture.storage.allowlistEnabled = true
        val id = created("Planets")
        editor.load()
        settle()
        PlaybackQueue.instance.replace(
            listOf(video("v2", AllowedChannel), video("v3", BlockedChannel)),
        )
        editor.add(editor.playlists!!.single(), null)
        settle()
        assertEquals(listOf("v2"), videosOf(id))
    }

    @Test
    fun `nothing of the queue is added while the Allowed Channels are unknown`() {
        fixture.storage.allowlistEnabled = true
        val id = created("Planets")
        editor.load()
        settle()
        val playlist = editor.playlists!!.single()
        fixture.allowedChannels.clear()
        val failing = AccessControl(fixture.storage, { error("database") }, { error("database") })
        val unsure = PlaylistEditor(scope, store, failing, host)
        told.clear()
        PlaybackQueue.instance.replace(listOf(video("v2", AllowedChannel)))
        unsure.add(playlist, null)
        settle()
        assertEquals(emptyList<String>(), videosOf(id))
        assertEquals(listOf("UNKNOWN_ERROR"), told)
    }

    @Test
    fun `nothing is added from an empty queue, and that is told`() {
        val id = created("Planets")
        editor.load()
        settle()
        told.clear()
        editor.add(editor.playlists!!.single(), null)
        settle()
        assertEquals(emptyList<String>(), videosOf(id))
        assertEquals(listOf("UNKNOWN_ERROR"), told)
    }

    @Test
    fun `playlists without a name aren't offered`() {
        created("Planets")
        runBlocking { fixture.userData.createPlaylist("") }
        editor.load()
        settle()
        assertEquals(listOf("Planets"), editor.playlists!!.map { it.name })
    }
}
