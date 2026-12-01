package com.github.libretube.shared.ui.playlist

import com.github.libretube.api.obj.Playlist
import com.github.libretube.api.obj.StreamItem
import com.github.libretube.constants.PreferenceKeys
import com.github.libretube.data.settings.InMemorySettingsStore
import com.github.libretube.db.obj.LocalPlaylist
import com.github.libretube.db.obj.SeriesOrder
import com.github.libretube.db.obj.WatchPosition
import com.github.libretube.enums.PlaylistType
import com.github.libretube.shared.ui.browse.AllowedChannel
import com.github.libretube.shared.ui.browse.BlockedChannel
import com.github.libretube.shared.ui.browse.BrowseFixture
import com.github.libretube.shared.ui.browse.FakeYouTube
import com.github.libretube.shared.ui.browse.settle
import com.github.libretube.shared.ui.browse.video
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PlaylistControllerTest {
    private val fixture = BrowseFixture()
    private val youTube = FakeYouTube(fixture)
    private val settings = InMemorySettingsStore()
    private val scope = CoroutineScope(SupervisorJob())

    /** Holds back loading until it is completed. */
    private var held: CompletableDeferred<Unit>? = null

    @After fun tearDown() = fixture.close()

    private fun source(id: String, type: PlaylistType) =
        PlaylistSource(
            id,
            type,
            { youTube.filtered },
            fixture.userData,
            fixture.accessControl,
        ) { ids ->
            held?.await()
            ids.map { it == "downloaded" }
        }

    private fun controller(id: String = "PL", type: PlaylistType = PlaylistType.PUBLIC) =
        PlaylistController(
            scope,
            source(id, type),
            PlaylistFollowing(id, type, fixture.series),
            settings,
        )

    private val controller = controller()

    private fun answer(
        vararg videos: StreamItem,
        owner: String? = AllowedChannel,
        next: String? = null,
    ) {
        youTube.answers["getPlaylist PL"] =
            Playlist(
                "Name",
                "Description",
                "cover",
                nextpage = next,
                uploader = "Owner",
                uploaderUrl = owner,
                videos = videos.size,
                relatedStreams = videos.toList(),
            )
    }

    private fun PlaylistController.show() {
        onShown()
        scope.settle()
    }

    private fun PlaylistController.ids() = state.shown.map { it.videoId }

    private fun series() = runBlocking { fixture.series.store.get("PL") }

    private fun watch(id: String) = runBlocking {
        fixture.database.watchPositionDao().insert(WatchPosition(id, Long.MAX_VALUE))
    }

    private fun queue(start: PlaylistRow? = null) = runBlocking {
        controller.queue(start).map { it.url }
    }

    private fun own(vararg ids: String) = runBlocking {
        val id =
            fixture.database
                .localPlaylistsDao()
                .createPlaylist(LocalPlaylist(name = "Mine"))
                .toString()
        fixture.userData.addToPlaylist(id, *ids.map { video(it) }.toTypedArray())
        id
    }
        .also { scope.settle() }

    private fun stored(id: String) = runBlocking {
        fixture.database.localPlaylistsDao().getById(id.toInt())!!.videos.map { it.videoId }
    }

    @Test
    fun `with the Allowlist on only videos of Allowed Channels are visible and played`() {
        fixture.storage.allowlistEnabled = true
        answer(video("a"), video("bad", BlockedChannel), video("unknown", null), next = "2")
        youTube.answers["getPlaylistNextPage PL 2"] =
            Playlist(relatedStreams = listOf(video("bad2", BlockedChannel), video("b")))
        controller.show()
        assertEquals(listOf("a"), controller.ids())
        controller.loadMore()
        scope.settle()
        assertEquals(listOf("a", "b"), controller.ids())
        assertEquals(listOf("a", "b"), queue())
        assertEquals(2, runBlocking { controller.shuffledQueue() }.size)
    }

    @Test
    fun `another channel's playlist shows neither its name nor its pictures`() {
        fixture.storage.allowlistEnabled = true
        answer(video("a"), owner = BlockedChannel)
        controller.show()
        assertEquals(listOf("a"), controller.ids())
        assertFalse(controller.state.isOwnerAllowed)
        assertNull(controller.state.thumbnailUrl)
        assertFalse(controller.state.canFollow)
        controller.toggleFollowed()
        scope.settle()
        assertNull(series())
    }

    @Test
    fun `turning on the Allowlist hides everything until it is loaded again`() {
        answer(video("a"), video("bad", BlockedChannel), owner = BlockedChannel)
        controller.show()
        assertEquals(listOf("a", "bad"), controller.ids())
        assertTrue(controller.state.isOwnerAllowed)
        fixture.storage.allowlistEnabled = true
        val loading = CompletableDeferred<Unit>()
        held = loading
        controller.onShown()
        assertEquals(emptyList<String>(), controller.ids())
        assertNull(controller.state.playlist)
        loading.complete(Unit)
        scope.settle()
        assertEquals(listOf("a"), controller.ids())
        assertFalse(controller.state.isOwnerAllowed)
    }

    @Test
    fun `videos and the owner disappear when a channel is unsubscribed elsewhere`() {
        fixture.storage.allowlistEnabled = true
        fixture.allowedChannels += BlockedChannel
        answer(video("a"), video("other", BlockedChannel), owner = BlockedChannel)
        controller.show()
        assertTrue(controller.state.canFollow)
        fixture.allowedChannels -= BlockedChannel
        controller.show()
        assertEquals(listOf("a"), controller.ids())
        assertFalse(controller.state.isOwnerAllowed)
        assertFalse(controller.state.canFollow)
        assertEquals(1, youTube.requests.size)
    }

    @Test
    fun `nothing that was loaded before is played after the Allowlist was turned on`() {
        answer(video("a"), video("bad", BlockedChannel))
        controller.show()
        fixture.storage.allowlistEnabled = true
        assertEquals(listOf("a"), queue())
        assertEquals(1, runBlocking { controller.shuffledQueue() }.size)
    }

    @Test
    fun `playlists can be followed and unfollowed`() {
        answer(video("a"))
        controller.show()
        assertTrue(controller.state.canFollow)
        assertNull(controller.state.series)
        controller.toggleFollowed()
        scope.settle()
        assertEquals("Name", series()?.playlistName)
        assertNotNull(controller.state.series)
        controller.toggleFollowed()
        scope.settle()
        assertNull(series())
        assertNull(controller.state.series)
    }

    @Test
    fun `following is refused once the Allowlist was turned on`() {
        answer(video("a"), owner = BlockedChannel)
        controller.show()
        assertTrue(controller.state.canFollow)
        fixture.storage.allowlistEnabled = true
        controller.toggleFollowed()
        scope.settle()
        assertNull(series())
        assertNull(controller.state.series)
        assertFalse(controller.state.canFollow)
    }

    @Test
    fun `a hidden Series looks unfollowed and can't be changed in any way`() {
        fixture.addSeries("PL", BlockedChannel, "a")
        fixture.storage.allowlistEnabled = true
        val before = series()
        // even if YouTube names another owner by now
        listOf(BlockedChannel, AllowedChannel).forEach { owner ->
            answer(video("a"), owner = owner)
            controller.show()
            assertNull(controller.state.series)
            assertFalse(controller.state.canFollow)
            controller.toggleFollowed()
            controller.changeOrder(SeriesOrder.NEWEST_FIRST)
            scope.settle()
            assertEquals(before, series())
        }
    }

    @Test
    fun `a Series that was hidden since can't be unfollowed or ordered`() {
        fixture.addSeries("PL", BlockedChannel, "a")
        answer(video("a"), owner = BlockedChannel)
        controller.show()
        assertNotNull(controller.state.series)
        val before = series()
        fixture.storage.allowlistEnabled = true
        controller.toggleFollowed()
        scope.settle()
        assertEquals(before, series())
        assertNull(controller.state.series)
        controller.changeOrder(SeriesOrder.NEWEST_FIRST)
        scope.settle()
        assertEquals(before, series())
    }

    @Test
    fun `opening a Series clears its dot and updates what is known about it`() {
        fixture.addSeries("PL", AllowedChannel, "a")
        answer(video("a"), video("b"))
        controller.show()
        val series = series()!!
        assertTrue(series.lastOpened > 0)
        assertEquals("Name", series.playlistName)
        assertEquals("cover", series.thumbnailUrl)
        assertEquals(2, series.videos)
    }

    @Test
    fun `a Series has its own order and continues with the next unwatched video`() {
        fixture.addSeries("PL", AllowedChannel)
        answer(
            video("b", uploaded = 2),
            video("c", uploaded = 3),
            video("a", uploaded = 1),
            video("d", uploaded = 4),
        )
        controller.show()
        assertEquals(listOf("b", "c", "a", "d"), controller.ids())
        controller.changeOrder(SeriesOrder.OLDEST_FIRST)
        scope.settle()
        assertEquals(SeriesOrder.OLDEST_FIRST, series()!!.order)
        assertEquals(listOf("a", "b", "c", "d"), controller.ids())

        watch("a")
        watch("c")
        assertEquals(listOf("b", "d"), queue())
        assertEquals(listOf("a", "b", "d"), queue(controller.state.shown.first()))
    }

    @Test
    fun `other playlists are played completely`() {
        answer(video("a"), video("b"))
        controller.show()
        watch("a")
        assertEquals(listOf("a", "b"), queue())
    }

    @Test
    fun `following elsewhere is noticed`() {
        answer(video("a"))
        controller.show()
        fixture.addSeries("PL", AllowedChannel)
        controller.onFollowedChanged()
        scope.settle()
        assertNotNull(controller.state.series)
    }

    @Test
    fun `a video can be in a public playlist more than once`() {
        answer(video("a"), video("a"))
        controller.show()
        assertEquals(2, controller.state.rows.map { it.key }.distinct().size)
        assertFalse(controller.state.hasMore)
    }

    @Test
    fun `pages the Allowlist hides completely are skipped, but not forever`() {
        fixture.storage.allowlistEnabled = true
        answer(video("a"), next = "2")
        youTube.answers["getPlaylistNextPage PL 2"] =
            Playlist(nextpage = "2", relatedStreams = listOf(video("bad", BlockedChannel)))
        controller.show()
        assertTrue(controller.state.hasMore)
        repeat(2) {
            controller.loadMore()
            scope.settle()
        }
        assertEquals(4, youTube.requests.size)
        assertFalse(controller.state.hasMore)
    }

    @Test
    fun `failures can be retried`() {
        controller.show()
        assertTrue(controller.state.hasFailed)
        answer(video("a"), next = "2")
        controller.retry()
        scope.settle()
        controller.loadMore()
        scope.settle()
        assertTrue(controller.state.hasFailed)
        assertEquals(listOf("a"), controller.ids())
        youTube.answers["getPlaylistNextPage PL 2"] = Playlist(relatedStreams = listOf(video("b")))
        controller.retry()
        scope.settle()
        assertEquals(listOf("a", "b"), controller.ids())
    }

    @Test
    fun `the user's playlists are sorted and searched`() {
        val id = own("b", "c", "a")
        settings.putInt(PreferenceKeys.PLAYLIST_SORT_ORDER, 4)
        val mine = controller(id, PlaylistType.PRIVATE)
        mine.show()
        assertEquals(listOf("a", "b", "c"), mine.ids())
        mine.changeSort(PlaylistSort.MOST_RECENT)
        assertEquals(listOf("a", "c", "b"), mine.ids())
        assertEquals(1, settings.getInt(PreferenceKeys.PLAYLIST_SORT_ORDER, 0))
        mine.search("TITLE C")
        assertEquals(listOf("c"), mine.ids())
        mine.search("uploader")
        assertEquals(3, mine.ids().size)
        assertFalse(mine.state.canFollow)
        settings.putInt(PreferenceKeys.PLAYLIST_SORT_ORDER, 99)
        assertEquals(
            PlaylistSort.LEAST_RECENT,
            controller(id, PlaylistType.PRIVATE).state.sort,
        )
    }

    @Test
    fun `every sort order is stored as the value it always had`() {
        val rows =
            listOf("b" to 2L, "c" to 1L, "a" to 3L).mapIndexed { index, (id, length) ->
                PlaylistRow(index, video(id, duration = length))
            }
        val sorted =
            PlaylistSort.entries.map { sort ->
                sort.sort(rows).joinToString("") {
                    it.videoId
                }
            }
        assertEquals(listOf("bca", "acb", "cba", "abc", "abc", "cba"), sorted)
    }

    @Test
    fun `removing a video can be undone`() {
        val id = own("a", "b", "c")
        val mine = controller(id, PlaylistType.PRIVATE)
        mine.show()
        val row = mine.state.rows[1]
        mine.remove(row)
        assertEquals(listOf("a", "c"), mine.ids())
        scope.settle()
        assertEquals(listOf("a", "c"), stored(id))
        assertEquals(row, mine.undoable?.row)
        mine.undo()
        scope.settle()
        assertEquals(listOf("a", "b", "c"), mine.ids())
        assertEquals(setOf("a", "b", "c"), stored(id).toSet())
        assertNull(mine.undoable)
        assertTrue(mine.state.rows.none { it.key == row.key })
    }

    @Test
    fun `a video that can't be removed comes back, and no other one is removed instead`() {
        val id = own("a", "b")
        val mine = controller(id, PlaylistType.PRIVATE)
        mine.show()
        runBlocking { fixture.userData.removeFromPlaylist(id, "a", -1) }
        mine.remove(mine.state.rows[0])
        scope.settle()
        assertEquals(listOf("b"), stored(id))
        assertEquals(listOf("a", "b"), mine.ids())
        assertNull(mine.undoable)
    }

    @Test
    fun `the user's playlist hides videos and covers of other channels`() {
        val id = own("a")
        runBlocking { fixture.userData.addToPlaylist(id, video("bad", BlockedChannel)) }
        fixture.storage.allowlistEnabled = true
        val mine = controller(id, PlaylistType.PRIVATE)
        mine.show()
        assertEquals(listOf("a"), mine.ids())
        assertEquals("thumbnail a", mine.state.thumbnailUrl)
        assertEquals(1, mine.state.videoCount)
    }

    @Test
    fun `undo gives a hidden video back to the playlist without showing it`() {
        val id = own("a", "b")
        val mine = controller(id, PlaylistType.PRIVATE)
        mine.show()
        mine.remove(mine.state.rows[0])
        scope.settle()
        fixture.storage.allowlistEnabled = true
        fixture.allowedChannels.clear()
        mine.undo()
        scope.settle()
        assertTrue("a" in stored(id))
        assertFalse("a" in mine.ids())
    }

    @Test
    fun `public playlists can't be changed`() {
        answer(video("a"))
        controller.show()
        controller.remove(controller.state.rows[0])
        assertEquals(listOf("a"), controller.ids())
    }

    @Test
    fun `what was added elsewhere, renamed or watched is shown`() {
        val id = own("a")
        val mine = controller(id, PlaylistType.PRIVATE)
        mine.show()
        runBlocking { fixture.userData.addToPlaylist(id, video("b")) }
        mine.show()
        assertEquals(listOf("a", "b"), mine.ids())
        mine.onEdited("New", null)
        mine.onEdited(null, "Text")
        assertEquals("New", mine.state.playlist?.name)
        assertEquals("Text", mine.state.playlist?.description)
        watch("a")
        mine.onWatchedChanged()
        scope.settle()
        assertEquals(Long.MAX_VALUE, mine.state.rows[0].positionMillis)
    }

    @Test
    fun `requests don't block the screen's thread`() {
        answer()
        youTube.answers["getPlaylistNextPage PL 2"] = Playlist()
        runBlocking {
            source("PL", PlaylistType.PUBLIC).run {
                playlist()
                page("2")
            }
        }
        assertFalse(Thread.currentThread() in youTube.threads)
    }
}
