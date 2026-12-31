package com.github.libretube.shared.ui.downloads

import com.github.libretube.constants.PreferenceKeys
import com.github.libretube.data.settings.InMemorySettingsStore
import com.github.libretube.db.obj.Download
import com.github.libretube.db.obj.DownloadItem
import com.github.libretube.db.obj.DownloadPlaylist
import com.github.libretube.db.obj.DownloadPlaylistVideosCrossRef
import com.github.libretube.db.obj.DownloadWithItems
import com.github.libretube.db.obj.WatchPosition
import com.github.libretube.enums.FileType
import com.github.libretube.shared.ui.browse.AllowedChannel
import com.github.libretube.shared.ui.browse.BlockedChannel
import com.github.libretube.shared.ui.browse.BrowseFixture
import com.github.libretube.shared.ui.browse.settle
import com.github.libretube.shared.ui.browse.uiScope
import com.github.libretube.shared.ui.browse.until
import com.github.libretube.shared.ui.browse.whileHeld
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

class DownloadsControllerTest {
    private val fixture = BrowseFixture()
    private val dao = fixture.database.downloadDao()
    private val settings = InMemorySettingsStore()
    private val scope = uiScope()
    private val sizes = mutableMapOf<Int, Long>()
    private val toggled = mutableListOf<List<Int>>()
    private var reads = 0
    private val platform =
        object : DownloadController {
            override val events = MutableSharedFlow<DownloadEvent>(extraBufferCapacity = 64)

            override fun toggle(itemIds: List<Int>) {
                toggled += itemIds
            }

            override fun resumeAll() = Unit

            override fun bytes(entry: DownloadWithItems): Map<Int, Long> {
                reads++
                return entry.downloadItems.associate { it.id to (sizes[it.id] ?: 100) }
            }

            override suspend fun delete(entry: DownloadWithItems) =
                dao.deleteDownload(entry.download)
        }
    private val source = DownloadsSource({ dao }, fixture.userData, fixture.accessControl, platform)
    private val controller = DownloadsController(scope, source, platform, settings)

    @After
    fun tearDown() {
        scope.cancel()
        fixture.close()
    }

    private fun add(
        id: String,
        channel: String = AllowedChannel,
        type: FileType = FileType.VIDEO,
        size: Long = 100,
    ): Int = runBlocking {
        dao.insertDownload(
            Download(
                id,
                "Title $id",
                uploader = channel,
                uploaderUrl = "/channel/$channel",
                duration = 100,
                thumbnailPath = "/thumbnail/$id",
            ),
        )
        dao.insertDownloadItem(
                DownloadItem(
                    type = type,
                    videoId = id,
                    fileName = id,
                    path = "/$id",
                    downloadSize = size,
                ),
            )
            .toInt()
    }

    private fun addPlaylist(id: String, vararg videos: String) = runBlocking {
        dao.insertPlaylist(DownloadPlaylist(id, "Name $id", "/cover/$id", "About $id"))
        videos.forEach {
            dao.insertPlaylistVideoConnection(DownloadPlaylistVideosCrossRef(id, it))
        }
    }

    /** The collector of events never ends. */
    private fun settle() = scope.settle(ongoing = 1)

    private fun show() {
        controller.onShown()
        settle()
    }

    private fun ids() = controller.state.shown.map { it.id }

    private fun playlists() = controller.state.shownPlaylists

    private fun stored() = runBlocking { dao.getAll().map { it.download.videoId } }

    private fun refs(id: String) = runBlocking {
        dao.getVideoIdsFromPlaylist(id).map { it.videoId }
    }

    private fun emit(id: Int, isRunning: Boolean = true) {
        until { platform.events.subscriptionCount.value > 0 }
        // waits for the buffer instead of dropping the event
        runBlocking { platform.events.emit(DownloadEvent(id, isRunning)) }
    }

    @Test
    fun `with the Allowlist on only downloads of Allowed Channels are visible`() {
        add("a")
        add("bad", BlockedChannel)
        fixture.storage.allowlistEnabled = true
        show()
        assertEquals(listOf("a"), ids())
    }

    @Test
    fun `turning on the Allowlist hides everything at once`() {
        add("a")
        add("bad", BlockedChannel)
        addPlaylist("PL", "bad")
        show()
        assertEquals(2, ids().size)
        fixture.storage.allowlistEnabled = true
        scope.whileHeld {
            controller.onShown()
            assertEquals(emptyList<String>(), ids())
            assertEquals(emptyList<DownloadPlaylistRow>(), playlists())
        }
        settle()
        assertEquals(listOf("a"), ids())
        assertEquals(emptyList<DownloadPlaylistRow>(), playlists())
    }

    @Test
    fun `downloads of a channel that is unsubscribed elsewhere disappear`() {
        fixture.storage.allowlistEnabled = true
        fixture.allowedChannels += BlockedChannel
        add("a")
        add("other", BlockedChannel)
        show()
        assertEquals(2, ids().size)
        fixture.allowedChannels -= BlockedChannel
        show()
        assertEquals(listOf("a"), ids())
    }

    @Test
    fun `playlists show nothing of hidden channels`() {
        add("a")
        add("bad", BlockedChannel)
        addPlaylist("PLall", "a")
        addPlaylist("PLmixed", "bad", "a")
        addPlaylist("PLbad", "bad")
        addPlaylist("7", "bad", "a")
        addPlaylist("PLempty")
        show()
        assertEquals(5, playlists().size)

        fixture.storage.allowlistEnabled = true
        show()
        val rows = playlists().associateBy { it.id }
        assertEquals(setOf("PLall", "PLmixed", "7"), rows.keys)
        assertEquals("Name PLall", rows["PLall"]?.title)
        assertEquals("/cover/PLall", rows["PLall"]?.thumbnailPath)
        // it may be a hidden channel's playlist
        assertEquals("Title a", rows["PLmixed"]?.title)
        assertEquals("", rows["PLmixed"]?.description)
        assertEquals("/thumbnail/a", rows["PLmixed"]?.thumbnailPath)
        assertEquals(setOf("a"), rows["PLmixed"]?.videoIds)
        // the user's own has their own name
        assertEquals("Name 7", rows["7"]?.title)
        assertEquals("/thumbnail/a", rows["7"]?.thumbnailPath)
    }

    @Test
    fun `deleting everything that is visible keeps what is hidden`() {
        add("a")
        add("bad", BlockedChannel)
        fixture.storage.allowlistEnabled = true
        show()
        controller.deleteAll(onlyWatched = false)
        settle()
        assertEquals(listOf("bad"), stored())
    }

    @Test
    fun `a download that was hidden since can't be deleted`() {
        add("bad", BlockedChannel)
        show()
        val row = controller.state.shown.single()
        fixture.storage.allowlistEnabled = true
        controller.delete(row)
        settle()
        assertEquals(listOf("bad"), stored())
    }

    @Test
    fun `deleting a playlist keeps hidden videos in it`() {
        add("a")
        add("bad", BlockedChannel)
        addPlaylist("PL", "bad", "a")
        fixture.storage.allowlistEnabled = true
        show()
        controller.deletePlaylist(playlists().single(), includeVideos = true)
        settle()
        assertEquals(listOf("bad"), stored())
        assertEquals(emptyList<DownloadPlaylistRow>(), playlists())
        fixture.storage.allowlistEnabled = false
        show()
        assertEquals("Name PL", playlists().single().title)
        assertEquals(listOf("bad"), refs("PL"))
    }

    @Test
    fun `a playlist that was hidden since can't be deleted`() {
        add("bad", BlockedChannel)
        addPlaylist("PL", "bad")
        show()
        val row = playlists().single()
        fixture.storage.allowlistEnabled = true
        controller.deletePlaylist(row, includeVideos = true)
        settle()
        assertEquals(listOf("bad"), stored())
        assertEquals(listOf("bad"), refs("PL"))
    }

    @Test
    fun `playlists are deleted with or without their videos`() {
        add("a")
        add("b")
        addPlaylist("PL1", "a")
        addPlaylist("PL2", "b")
        show()
        controller.deletePlaylist(playlists()[0], includeVideos = false)
        settle()
        assertEquals(listOf("a", "b"), stored())
        controller.deletePlaylist(playlists()[0], includeVideos = true)
        settle()
        assertEquals(listOf("a"), stored())
        assertEquals(emptyList<DownloadPlaylistRow>(), playlists())
    }

    @Test
    fun `only watched videos, or only what was searched for, are deleted if wanted`() {
        listOf("a", "b", "c").forEach { add(it) }
        runBlocking {
            fixture.database.watchPositionDao().insert(WatchPosition("a", Long.MAX_VALUE))
        }
        show()
        controller.deleteAll(onlyWatched = true)
        settle()
        assertEquals(listOf("b", "c"), stored())
        controller.search("title C")
        controller.deleteAll(onlyWatched = false)
        settle()
        assertEquals(listOf("b"), stored())
    }

    @Test
    fun `deleting everything is offered where there are videos, and asks first`() {
        show()
        assertTrue(controller.screenActions.isEmpty())
        add("a")
        show()
        controller.screenActions.single().onClick()
        assertTrue(controller.confirmsDeleteAll)
        assertEquals(listOf("a"), stored())
        controller.selectTab(DownloadTab.PLAYLIST)
        assertTrue(controller.screenActions.isEmpty())
    }

    @Test
    fun `videos, audio and playlists have their own tabs`() {
        add("a")
        add("b", type = FileType.AUDIO)
        add("c", type = FileType.SUBTITLE)
        addPlaylist("PL", "b", "a")
        show()
        assertEquals(listOf("a"), ids())
        controller.selectTab(DownloadTab.AUDIO)
        assertEquals(listOf("b"), ids())
        controller.selectTab(DownloadTab.PLAYLIST)
        assertTrue(controller.state.showsPlaylists)
        controller.openPlaylist(playlists().single())
        assertFalse(controller.state.showsPlaylists)
        assertEquals(setOf("a", "b"), ids().toSet())
        controller.closePlaylist()
        assertTrue(controller.state.showsPlaylists)
    }

    @Test
    fun `an open playlist closes when it is gone`() {
        add("a")
        addPlaylist("PL", "a")
        show()
        controller.selectTab(DownloadTab.PLAYLIST)
        controller.openPlaylist(playlists().single())
        fixture.storage.allowlistEnabled = true
        fixture.allowedChannels.clear()
        show()
        assertNull(controller.state.openPlaylist)
        assertEquals(emptyList<String>(), ids())
    }

    @Test
    fun `sort orders are stored as the values they always had`() {
        add("b", size = 300)
        add("c", "A", size = 100)
        add("a", "Z", size = 200)
        show()
        assertEquals(DownloadSort.NEWEST, controller.state.sort)
        val orders =
            DownloadSort.entries.map {
                controller.changeSort(it)
                assertEquals(
                    it.ordinal,
                    settings.getInt(PreferenceKeys.SELECTED_DOWNLOAD_SORT_TYPE, -1),
                )
                ids().joinToString("")
            }
        assertEquals(listOf("bca", "acb", "abc", "bca", "cba", "cab"), orders)
        assertFalse(controller.state.newestPlaylistsFirst)
        controller.sortPlaylists(newestFirst = true)
        val again = DownloadsController(scope, source, platform, settings)
        assertTrue(again.state.newestPlaylistsFirst)
        assertEquals(DownloadSort.SIZE, again.state.sort)
    }

    @Test
    fun `unfinished downloads can be continued`() {
        val id = add("a")
        add("b")
        sizes[id] = 40
        show()
        assertTrue(controller.state.canResume)
        val snapshot = controller.state
        assertSame(snapshot.shown, snapshot.shown)
        assertFalse(snapshot.copy(query = "no matches").canResume)
        assertFalse(snapshot.copy(active = setOf(id)).canResume)
        assertTrue(snapshot.copy(tab = DownloadTab.PLAYLIST).shown.isEmpty())
        assertEquals(snapshot.shown.reversed(), snapshot.copy(sort = DownloadSort.OLDEST).shown)
        val row = controller.state.shown.single { it.id == "a" }
        assertFalse(row.isComplete)
        assertEquals(40L, row.currentBytes)
        controller.toggle(row)
        assertEquals(listOf(listOf(id)), toggled)
        assertTrue(controller.state.shown.single { it.id == "b" }.isComplete)
    }

    @Test
    fun `progress is followed without reading every file for every event`() {
        val id = add("a")
        repeat(20) { add("other $it") }
        sizes[id] = 10
        show()
        val before = reads
        sizes[id] = 50
        repeat(100) { emit(id) }
        until { controller.state.shown.single { it.id == "a" }.currentBytes == 50L }
        assertTrue(controller.state.isActive(controller.state.rows.first()))
        assertFalse(controller.state.canResume)
        assertTrue("${reads - before} reads", reads - before <= 3)
        sizes[id] = 100
        emit(id, isRunning = false)
        until { controller.state.shown.single { it.id == "a" }.isComplete }
        assertEquals(emptySet<Int>(), controller.state.active)
        // nothing is left waiting to read again
        settle()
        assertTrue("${reads - before} reads", reads - before <= 5)
    }

    @Test
    fun `a download that was started elsewhere appears, unless it is hidden`() {
        show()
        fixture.storage.allowlistEnabled = true
        show()
        val id = add("a")
        add("bad", BlockedChannel)
        emit(id)
        until { ids() == listOf("a") }
    }

    @Test
    fun `sizes become known while downloading`() {
        val id = add("a", size = -1)
        sizes[id] = 0
        show()
        val row = controller.state.shown.single()
        assertFalse(row.isComplete)
        assertEquals(listOf(id), row.unfinished)
        runBlocking {
            dao.updateDownloadItem(row.entry.downloadItems.single().copy(downloadSize = 80))
        }
        emit(id)
        until { controller.state.shown.single().totalBytes == 80L }
        // some never do
        assertTrue(row.copy(bytes = mapOf(id to 5L)).isComplete)
    }

    @Test
    fun `failing to load can be retried`() {
        add("a")
        fixture.breakDatabase()
        val broken =
            DownloadsController(
                scope,
                DownloadsSource(
                    { error("broken") },
                    fixture.userData,
                    fixture.accessControl,
                    platform,
                ),
                platform,
                settings,
            )
        broken.onShown()
        until { broken.state.hasFailed }
        assertEquals(emptyList<DownloadRow>(), broken.state.shown)
    }

    @Test
    fun `options depend on where and what is playing`() {
        val all = downloadOptions(isOnline = true, canQueue = true)
        assertEquals(DownloadOption.entries, all)
        val offline = downloadOptions(isOnline = false, canQueue = false)
        assertFalse(DownloadOption.GO_TO_VIDEO in offline)
        assertFalse(DownloadOption.PLAY_NEXT in offline)
        assertTrue(DownloadOption.DELETE in offline)
    }
}
