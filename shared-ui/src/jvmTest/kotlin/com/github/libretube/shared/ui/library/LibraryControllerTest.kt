package com.github.libretube.shared.ui.library

import com.github.libretube.api.obj.Playlists
import com.github.libretube.constants.PreferenceKeys
import com.github.libretube.data.settings.InMemorySettingsStore
import com.github.libretube.db.obj.WatchPosition
import com.github.libretube.shared.ui.browse.AllowedChannel
import com.github.libretube.shared.ui.browse.BlockedChannel
import com.github.libretube.shared.ui.browse.BrowseFixture
import com.github.libretube.shared.ui.resources.Res
import com.github.libretube.shared.ui.resources.least_recent
import com.github.libretube.shared.ui.resources.most_recent
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import kotlin.coroutines.cancellation.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.job
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class LibraryControllerTest {
    private val fixture = BrowseFixture()
    private val settings = InMemorySettingsStore()
    private val dispatcher = Executors.newSingleThreadExecutor().asCoroutineDispatcher()
    private val scope = CoroutineScope(Job() + dispatcher)
    private val controller =
        LibraryController(
            scope,
            LibrarySource(fixture.userData, fixture.series),
            settings,
        ) {
            fixture.accessControl.policy.allowlistEnabled
        }

    @After
    fun tearDown() {
        fixture.close()
        dispatcher.close()
    }

    private fun settle() = runBlocking { scope.coroutineContext.job.children.forEach { it.join() } }

    private fun reload() {
        controller.reload()
        settle()
    }

    private fun seriesIds() = controller.state.series.map { it.series.playlistId }

    @Test
    fun `with the Allowlist on only Series of Allowed Channels are visible`() {
        fixture.addSeries("good", AllowedChannel, "a")
        fixture.addSeries("bad", BlockedChannel, "b")
        fixture.storage.allowlistEnabled = true
        reload()
        assertEquals(listOf("good"), seriesIds())
        fixture.storage.allowlistEnabled = false
        reload()
        assertEquals(listOf("good", "bad").sorted(), seriesIds().sorted())
    }

    @Test
    fun `playlists only count videos of Allowed Channels`() {
        fixture.addPlaylist("mix", AllowedChannel, BlockedChannel, BlockedChannel)
        fixture.storage.allowlistEnabled = true
        reload()
        assertEquals(1L, controller.state.playlists.single().videos)
    }

    @Test
    fun `nothing loaded without the Allowlist stays on screen once it is on`() {
        fixture.addSeries("bad", BlockedChannel)
        reload()
        assertEquals(listOf("bad"), seriesIds())
        fixture.storage.allowlistEnabled = true
        val mayLoad = CountDownLatch(1)
        dispatcher.executor.execute { mayLoad.await() }
        controller.reload()
        // even before the new content has arrived
        assertTrue(controller.state.isLoading)
        assertEquals(emptyList<String>(), seriesIds())
        mayLoad.countDown()
        settle()
        assertEquals(emptyList<String>(), seriesIds())
    }

    @Test
    fun `a Series leaves when its channel is unsubscribed`() {
        fixture.addSeries("good", AllowedChannel)
        fixture.storage.allowlistEnabled = true
        reload()
        fixture.allowedChannels.clear()
        reload()
        assertEquals(emptyList<String>(), seriesIds())
    }

    @Test
    fun `unwatched counts ignore watched videos`() {
        fixture.addSeries("s", AllowedChannel, "a", "b", "c")
        runBlocking {
            fixture.database.watchPositionDao().insert(WatchPosition("a", 100_000))
        }
        reload()
        assertEquals(2, controller.state.series.single().summary?.unwatched)
    }

    @Test
    fun `unfollowing keeps the row until the next reload so that it can be undone`() {
        fixture.addSeries("s", AllowedChannel)
        reload()
        controller.toggleFollowed(controller.state.series.single())
        settle()
        assertFalse(controller.state.series.single().isFollowed)
        assertNull(runBlocking { fixture.database.seriesDao().findById("s") })

        controller.toggleFollowed(controller.state.series.single())
        settle()
        assertTrue(controller.state.series.single().isFollowed)
        assertEquals("s", runBlocking { fixture.database.seriesDao().findById("s") }?.playlistId)

        controller.toggleFollowed(controller.state.series.single())
        settle()
        reload()
        assertEquals(emptyList<String>(), seriesIds())
    }

    @Test
    fun `playlists are sorted as chosen and the choice is remembered`() {
        listOf("b", "C", "a").forEach { fixture.addPlaylist(it) }
        fun names() = controller.state.playlists.map { it.name }
        reload()
        assertEquals(listOf("b", "C", "a"), names())
        mapOf(
                PlaylistOrder.NEWEST to listOf("a", "C", "b"),
                PlaylistOrder.ALPHABETIC to listOf("a", "b", "C"),
                PlaylistOrder.ALPHABETIC_REVERSED to listOf("C", "b", "a"),
                PlaylistOrder.OLDEST to listOf("b", "C", "a"),
            )
            .forEach { (order, expected) ->
                controller.changeOrder(order)
                settle()
                assertEquals(expected, names())
                assertEquals(order.key, settings.getString(PreferenceKeys.PLAYLISTS_ORDER, ""))
            }
    }

    @Test
    fun `stored sort values keep their meaning and their labels`() {
        val oldestFirst = listOf(Playlists("1"), Playlists("2"))
        assertEquals("1", PlaylistOrder.of("creation_date").sort(oldestFirst).first().id)
        assertEquals("2", PlaylistOrder.of("creation_date_reversed").sort(oldestFirst).first().id)
        assertEquals(Res.string.least_recent, PlaylistOrder.of("creation_date").title)
        assertEquals(Res.string.most_recent, PlaylistOrder.of("creation_date_reversed").title)
        assertEquals(PlaylistOrder.OLDEST, PlaylistOrder.of("unknown"))
    }

    @Test
    fun `a failure keeps what is known and is reported`() {
        fixture.addPlaylist("kept")
        reload()
        assertFalse(controller.state.failed)
        fixture.storage.allowlistEnabled = false
        fixture.breakDatabase()
        reload()
        assertTrue(controller.state.failed)
        assertEquals("kept", controller.state.playlists.single().name)
    }

    @Test
    fun `cancellation is not swallowed`() {
        assertThrows(CancellationException::class.java) {
            runBlocking { attempt { throw CancellationException("left the screen") } }
        }
    }
}
