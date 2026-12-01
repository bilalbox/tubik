package com.github.libretube.shared.ui.history

import com.github.libretube.constants.PreferenceKeys
import com.github.libretube.data.settings.InMemorySettingsStore
import com.github.libretube.db.obj.WatchPosition
import com.github.libretube.enums.WatchHistoryStatus
import com.github.libretube.shared.ui.browse.AllowedChannel
import com.github.libretube.shared.ui.browse.BlockedChannel
import com.github.libretube.shared.ui.browse.BrowseFixture
import com.github.libretube.shared.ui.browse.uiScope
import com.github.libretube.shared.ui.browse.whileHeld
import kotlinx.coroutines.Job
import kotlinx.coroutines.job
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class WatchHistoryControllerTest {
    private val fixture = BrowseFixture()
    private val settings = InMemorySettingsStore()
    private val scope = uiScope(Job())
    private val source =
        WatchHistorySource(
            fixture.userData,
            fixture.accessControl,
            areDownloaded = { ids -> ids.map { it == "a0" } },
            clearWatchPositions = { fixture.database.watchPositionDao().deleteAll() },
        )
    private val controller = WatchHistoryController(scope, source, settings)

    @After fun tearDown() = fixture.close()

    private fun settle() = runBlocking { scope.coroutineContext.job.children.forEach { it.join() } }

    private fun shown() {
        controller.onShown()
        settle()
    }

    private fun ids() = controller.rows.map { it.videoId }

    private fun addPosition(videoId: String, millis: Long) = runBlocking {
        fixture.database.watchPositionDao().insert(WatchPosition(videoId, millis))
    }

    @Test
    fun `with the Allowlist on only videos of Allowed Channels are visible`() {
        fixture.addHistory("good", AllowedChannel)
        fixture.addHistory("bad", BlockedChannel)
        fixture.storage.allowlistEnabled = true
        shown()
        assertEquals(listOf("good"), ids())
    }

    @Test
    fun `turning the Allowlist on clears the list at once`() {
        fixture.addHistory("bad", BlockedChannel)
        shown()
        assertEquals(listOf("bad"), ids())
        fixture.storage.allowlistEnabled = true
        scope.whileHeld {
            controller.onShown()
            assertEquals(emptyList<String>(), ids())
        }
        settle()
        assertEquals(emptyList<String>(), ids())
    }

    @Test
    fun `videos leave when their channel is unsubscribed, the others stay`() {
        fixture.allowedChannels += BlockedChannel
        fixture.addHistory("stays", AllowedChannel)
        fixture.addHistory("leaves", BlockedChannel)
        fixture.storage.allowlistEnabled = true
        shown()
        assertEquals(setOf("stays", "leaves"), ids().toSet())
        fixture.allowedChannels -= BlockedChannel
        shown()
        assertEquals(listOf("stays"), ids())
    }

    @Test
    fun `a page that the Allowlist hides completely is skipped`() {
        fixture.addHistory("good", AllowedChannel)
        repeat(25) { fixture.addHistory("bad$it", BlockedChannel) }
        fixture.storage.allowlistEnabled = true
        shown()
        assertEquals(listOf("good"), ids())
        assertFalse(controller.isLoading)
    }

    @Test
    fun `pages are loaded one after the other, newest first`() {
        repeat(23) { fixture.addHistory("a$it", AllowedChannel) }
        shown()
        assertEquals((22 downTo 13).map { "a$it" }, ids())
        controller.loadMore()
        settle()
        controller.loadMore()
        settle()
        controller.loadMore()
        settle()
        assertEquals((22 downTo 0).map { "a$it" }, ids())
        assertEquals(listOf("a0"), controller.rows.filter { it.isDownloaded }.map { it.videoId })
    }

    @Test
    fun `chips select what is listed and are remembered`() {
        fixture.addHistory("new", AllowedChannel)
        fixture.addHistory("finished", AllowedChannel)
        addPosition("finished", 100_000)
        shown()
        assertEquals(2, controller.rows.size)

        controller.changeStatus(continueWatching = false, finished = true)
        settle()
        assertEquals(WatchHistoryStatus.FINISHED, controller.status)
        assertEquals(listOf("finished"), ids())
        val restored = WatchHistoryController(scope, source, settings)
        assertEquals(WatchHistoryStatus.FINISHED, restored.status)

        controller.changeStatus(continueWatching = true, finished = false)
        settle()
        assertEquals(listOf("new"), ids())
        controller.changeStatus(continueWatching = false, finished = false)
        assertEquals(WatchHistoryStatus.ALL, controller.status)
        settle()
        settings.putInt(PreferenceKeys.SELECTED_HISTORY_STATUS_FILTER, 99)
        val broken = WatchHistoryController(scope, source, settings)
        assertEquals(WatchHistoryStatus.ALL, broken.status)
    }

    @Test
    fun `marking as watched fills the bar, as unwatched removes the row`() {
        fixture.addHistory("a", AllowedChannel)
        fixture.addHistory("b", AllowedChannel)
        shown()
        controller.onWatchedChanged("a", isWatched = true)
        val marked = controller.rows.single { it.videoId == "a" }
        assertEquals(Long.MAX_VALUE, marked.positionMillis)
        controller.onWatchedChanged("a", isWatched = false)
        assertEquals(listOf("b"), ids())

        controller.changeStatus(continueWatching = true, finished = false)
        settle()
        controller.onWatchedChanged("b", isWatched = true)
        assertFalse("b" in ids())
    }

    @Test
    fun `removing a row deletes it from the history`() {
        fixture.addHistory("a", AllowedChannel)
        shown()
        controller.remove(controller.rows.single())
        settle()
        assertEquals(emptyList<String>(), ids())
        assertTrue(runBlocking { fixture.database.watchHistoryDao().getAll() }.isEmpty())
    }

    @Test
    fun `clearing keeps watch positions unless asked to clear them too`() {
        fun positions() = runBlocking { fixture.database.watchPositionDao().getAll().size }
        fixture.addHistory("a", AllowedChannel)
        addPosition("a", 50_000)
        shown()
        controller.clear(alsoPositions = false)
        settle()
        assertEquals(emptyList<String>(), ids())
        assertTrue(runBlocking { fixture.database.watchHistoryDao().getAll() }.isEmpty())
        assertEquals(1, positions())

        controller.clear(alsoPositions = true)
        settle()
        assertEquals(0, positions())
    }

    @Test
    fun `a database failure ends loading without rows`() {
        fixture.breakDatabase()
        shown()
        assertEquals(emptyList<String>(), ids())
        assertFalse(controller.isLoading)
    }
}
