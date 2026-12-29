package com.github.libretube.shared.ui.player

import com.github.libretube.api.obj.StreamItem
import com.github.libretube.data.settings.InMemorySettingsStore
import com.github.libretube.domain.PlaybackQueue
import com.github.libretube.shared.ui.browse.AllowedChannel
import com.github.libretube.shared.ui.browse.BlockedChannel
import com.github.libretube.shared.ui.browse.BrowseFixture
import com.github.libretube.util.AccessControl
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.cancelChildren
import kotlinx.coroutines.job
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class QueueControllerTest {
    private val fixture = BrowseFixture()
    private val scope = CoroutineScope(Job() + UnconfinedTestDispatcher())
    private val errors = mutableListOf<Exception>()
    private val settings = InMemorySettingsStore()
    private val queue = PlaybackQueue(settings = { settings })
    private val controller =
        QueueController(scope, fixture.accessControl, fixture.watchState, queue) { errors += it }

    /** What goes on until the queue is closed. */
    private val following = mutableSetOf<Job>()

    private fun item(id: String, channel: String = AllowedChannel) =
        StreamItem(
            url = id,
            title = "Title $id",
            uploaderName = "Channel $id",
            uploaderUrl = "/channel/$channel",
            duration = 100,
        )

    @Before
    fun setUp() {
        queue.add(listOf(item("a"), item("blocked", BlockedChannel), item("b"), item("c")))
        queue.updateCurrent(item("a"))
    }

    @After
    fun tearDown() {
        controller.close()
        settle()
        scope.coroutineContext.job.cancelChildren()
        fixture.close()
    }

    private fun settle() = runBlocking {
        (scope.coroutineContext.job.children.toList() - following).forEach { it.join() }
    }

    private fun open(allowlist: Boolean = false) {
        fixture.storage.allowlistEnabled = allowlist
        controller.follow()
        settle()
    }

    private fun QueueController.follow() {
        val before = scope.coroutineContext.job.children.toSet()
        open()
        following += scope.coroutineContext.job.children.toSet() - before
    }

    private fun change(action: () -> Unit) {
        action()
        settle()
    }

    private val shown
        get() = controller.state.items.map { it.videoId }

    private val queued
        get() = queue.streams.map { it.videoId }

    @Test
    fun `adding an alternate URL leaves one removable row past hidden videos`() {
        open(allowlist = true)
        change { queue.add(listOf(item("/watch?v=b"))) }
        assertEquals(listOf("a", "c", "b"), shown)
        change { controller.remove(item("b")) }
        assertEquals(listOf("a", "blocked", "c"), queued)
    }

    @Test
    fun `the whole queue is shown while the Allowlist is off`() {
        open()
        assertEquals(listOf("a", "blocked", "b", "c"), shown)
        assertEquals("a", controller.state.currentId)
    }

    @Test
    fun `videos the Allowlist hides are not shown, also after the queue changed`() {
        open(allowlist = true)
        assertEquals(listOf("a", "b", "c"), shown)
        change { queue.add(listOf(item("d"), item("other", BlockedChannel))) }
        assertEquals(listOf("a", "b", "c", "d"), shown)
    }

    @Test
    fun `nothing is left from before the Allowlist was turned on`() {
        var isSlow = false
        val accessControl =
            AccessControl(
                fixture.storage,
                { if (isSlow) awaitCancellation() else fixture.allowedChannels.toSet() },
            )
        val controller = QueueController(scope, accessControl, fixture.watchState, queue)
        change { controller.follow() }
        assertEquals(4, controller.state.items.size)
        controller.close()
        isSlow = true
        fixture.storage.allowlistEnabled = true
        controller.open()
        controller.close()
        scope.coroutineContext.job.cancelChildren()
        assertEquals(emptyList<StreamItem>(), controller.state.items)
    }

    @Test
    fun `hidden videos are neither marked nor removed`() {
        open(allowlist = true)
        change { controller.watched.markWatched() }
        runBlocking {
            assertEquals(Long.MAX_VALUE, fixture.watchState.position("b"))
            assertNull(fixture.watchState.position("blocked"))
            fixture.watchState.restorePosition("blocked", Long.MAX_VALUE)
        }
        change { controller.watched.removeWatched() }
        assertEquals(listOf("a", "blocked"), queued)
        fixture.addHistory("a", AllowedChannel)
        fixture.addHistory("blocked", BlockedChannel)
        change { controller.watched.markUnwatched() }
        runBlocking {
            assertFalse(fixture.watchState.inHistory("a"))
            assertTrue(fixture.watchState.inHistory("blocked"))
            assertNull(fixture.watchState.position("a"))
            assertEquals(Long.MAX_VALUE, fixture.watchState.position("blocked"))
        }
    }

    @Test
    fun `moving puts a video where the target is, past hidden ones`() {
        open(allowlist = true)
        change { controller.move(item("b"), item("a")) }
        assertEquals(listOf("b", "a", "c"), shown)
        assertEquals(listOf("b", "a", "blocked", "c"), queued)
        change { controller.move(item("b"), item("c")) }
        assertEquals(listOf("a", "c", "b"), shown)
        assertEquals(listOf("a", "blocked", "c", "b"), queued)
    }

    @Test
    fun `a hidden video can neither be played nor removed`() {
        open(allowlist = true)
        assertFalse(controller.select(item("blocked", BlockedChannel)))
        change { controller.remove(item("blocked", BlockedChannel)) }
        assertEquals("a", queue.current?.videoId)
        assertEquals(listOf("a", "blocked", "b", "c"), queued)
    }

    @Test
    fun `a hidden video can't be moved`() {
        open(allowlist = true)
        change { controller.move(item("blocked", BlockedChannel), item("a")) }
        assertEquals(listOf("a", "blocked", "b", "c"), queued)
    }

    @Test
    fun `the current video can't be removed`() {
        open()
        change { controller.remove(item("a")) }
        change { controller.remove(item("b")) }
        change { controller.remove(item("gone")) }
        assertEquals(listOf("a", "blocked", "c"), shown)
    }

    @Test
    fun `clearing keeps the current video`() {
        open()
        change { queue.updateCurrent(item("b")) }
        change { controller.clear() }
        assertEquals(listOf("b"), queued)
    }

    @Test
    fun `selecting makes a video current, unless it left the queue`() {
        open()
        assertTrue(controller.select(item("c")))
        settle()
        assertEquals("c", controller.state.currentId)
        assertFalse(controller.select(item("gone")))
        assertEquals("c", queue.current?.videoId)
    }

    @Test
    fun `the repeat mode goes around`() {
        open()
        val modes =
            List(3) {
                change { controller.switchRepeatMode() }
                controller.state.repeatMode
            }
        assertEquals(
            listOf(
                PlaybackQueue.REPEAT_MODE_ONE,
                PlaybackQueue.REPEAT_MODE_ALL,
                PlaybackQueue.REPEAT_MODE_OFF,
            ),
            modes,
        )
    }

    @Test
    fun `sorting orders the queue, and shuffling leaves what was played`() {
        open()
        queue.replace(
            listOf(
                item("a").copy(views = 1, uploaded = 3, uploaderName = "B"),
                item("b").copy(views = 2, uploaded = 1, uploaderName = "C"),
                item("c").copy(views = 3, uploaded = 2, uploaderName = "A"),
            ),
        )
        val orders =
            listOf(
                QueueOrder.CREATION_DATE to listOf("b", "c", "a"),
                QueueOrder.MOST_VIEWS to listOf("c", "b", "a"),
                QueueOrder.UPLOADER_NAME to listOf("c", "a", "b"),
                QueueOrder.REVERSE to listOf("b", "a", "c"),
            )
        orders.forEach { (order, expected) ->
            change { controller.sort(order) }
            assertEquals(order.name, expected, shown)
        }
        // b, a, c with a being played
        change { controller.sort(QueueOrder.SHUFFLE) }
        assertEquals(listOf("b", "a", "c"), shown)
    }

    @Test
    fun `a closed queue is no longer followed`() {
        open()
        controller.close()
        change { queue.add(listOf(item("d"))) }
        assertEquals(4, shown.size)
    }

    @Test
    fun `a failing database is reported`() {
        open()
        fixture.breakDatabase()
        change { controller.watched.removeWatched() }
        assertEquals(1, errors.size)
        assertEquals(4, queued.size)
    }
}
