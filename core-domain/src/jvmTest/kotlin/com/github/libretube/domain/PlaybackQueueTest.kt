package com.github.libretube.domain

import com.github.libretube.api.obj.StreamItem
import com.github.libretube.data.settings.InMemorySettingsStore
import com.github.libretube.domain.settings.AppSettings
import com.github.libretube.enums.PlaylistType
import java.io.IOException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.FlowCollector
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class PlaybackQueueTest {
    private val settings = InMemorySettingsStore()
    private var allowsRelated = true
    private var load: suspend FlowCollector<List<StreamItem>>.() -> Unit = {}
    private val loaded = mutableListOf<QueueSource>()
    private val queue =
        PlaybackQueue(
            settings = { settings },
            canPlayRelated = { isOn -> isOn && allowsRelated },
            loader = { source ->
                loaded += source
                flow { load() }
            },
            scope = CoroutineScope(UnconfinedTestDispatcher()),
        )

    private fun item(id: String) = StreamItem(url = id, title = "Video $id", duration = 60)

    private fun items(ids: String) = ids.map { item(it.toString()) }

    private val shown
        get() = queue.streams.joinToString("") { it.url.orEmpty() }

    /** [queued] is being played at [current]. */
    private fun play(queued: String, current: String) {
        queue.replace(items(queued))
        queue.updateCurrent(item(current))
    }

    private fun after(related: String = "", isVisible: Boolean = false) =
        queue.afterVideo(items(related), isVisible)

    @Test
    fun `adding again moves a video to the end unless skipping existing entries`() {
        val a = item("a")
        val b = item("b")
        val updated = item("/watch?v=a")
        queue.add(listOf(a, b, updated), skipsExisting = true)
        assertEquals(listOf(a, b), queue.streams)
        queue.updateCurrent(updated)
        assertEquals(0, queue.contents.value.currentIndex)
        queue.add(listOf(updated, b.copy(title = " ")))
        assertEquals(listOf(b, updated), queue.streams)
        assertEquals(1, queue.contents.value.currentIndex)
        queue.edit { listOf(a, b, updated) }
        assertEquals(listOf(a, b), queue.streams)
    }

    @Test
    fun `next and previous respect Repeat All`() {
        play("ab", "b")
        assertNull(queue.nextId)
        assertEquals("a", queue.previousId)
        queue.repeatMode = PlaybackQueue.REPEAT_MODE_ALL
        assertEquals("a", queue.nextId)
        queue.updateCurrent(item("a"))
        assertEquals("b", queue.previousId)
    }

    @Test
    fun `play next puts a video after the current one, also if it was queued elsewhere`() {
        queue.addAsNext(item("a"))
        queue.addAsNext(item("a"))
        assertEquals("a", shown)
        play("abc", "b")
        queue.addAsNext(item("d"))
        assertEquals("abdc", shown)
        val updated = item("/watch?v=a").copy(title = "Updated")
        queue.addAsNext(updated)
        queue.addAsNext(item("/watch?v=b"))
        assertEquals(listOf(item("b"), updated, item("d"), item("c")), queue.streams)
        assertEquals("a", queue.nextId)
    }

    @Test
    fun `videos without a URL are told apart by everything else`() {
        val a = StreamItem(title = "First")
        val b = StreamItem(title = "Second")
        queue.updateCurrent(a)
        queue.addAsNext(b)
        queue.addAsNext(a)
        assertEquals(listOf(a, b), queue.streams)
    }

    @Test
    fun `playing something else drops what was to come, and maybe what was before`() {
        play("abc", "b")
        queue.open(keepsPrevious = true)
        assertEquals("ab", shown)
        queue.open(keepsQueue = true)
        assertEquals("ab", shown)
        queue.open()
        assertEquals("", shown)
        assertNull(queue.current)
    }

    @Test
    fun `every change is told, also of repeating`() = runTest {
        val told = mutableListOf<String>()
        val job =
            launch(UnconfinedTestDispatcher(testScheduler)) {
                queue.contents.collect { told += "$shown${queue.nextId}" }
            }
        queue.updateCurrent(item("a"))
        queue.add(items("b"))
        queue.updateCurrent(item("b"))
        queue.repeatMode = PlaybackQueue.REPEAT_MODE_ALL
        queue.repeatMode = PlaybackQueue.REPEAT_MODE_OFF
        job.cancel()
        queue.clear()
        assertEquals(listOf("null", "anull", "abb", "abnull", "aba", "abnull"), told)
    }

    @Test
    fun `a player that ends doesn't clear a queue that was started since`() {
        play("ab", "a")
        val old = queue.contents.value.id
        queue.replace(items("cd"))
        queue.clear(old)
        assertEquals("cd", shown)
        queue.clear(queue.contents.value.id)
        assertEquals("", shown)
    }

    @Test
    fun `the next video of the queue follows, and then a related one that isn't live`() {
        play("ab", "a")
        assertEquals(AfterVideo.Play("b"), after(related = "x"))
        queue.updateCurrent(item("b"))
        val live = item("l").copy(duration = -1)
        assertEquals(AfterVideo.Play("x"), queue.afterVideo(listOf(live, item("x")), false))
        assertEquals(AfterVideo.Stop, after())
    }

    @Test
    fun `no related video follows when they are off, not allowed, or offline`() {
        play("a", "a")
        AppSettings.RelatedVideos.write(settings, false)
        assertEquals(AfterVideo.Stop, after(related = "x"))
        AppSettings.RelatedVideos.write(settings, true)
        allowsRelated = false
        assertEquals(AfterVideo.Stop, after(related = "x"))
        allowsRelated = true
        queue.isOffline = true
        assertEquals(AfterVideo.Stop, after(related = "x"))
    }

    @Test
    fun `without Autoplay nothing starts by itself, except the same video with Repeat One`() {
        play("ab", "a")
        queue.isAutoplayOn = false
        assertEquals(AfterVideo.Stop, after(related = "x"))
        queue.repeatMode = PlaybackQueue.REPEAT_MODE_ALL
        assertEquals(AfterVideo.Stop, after(related = "x"))
        assertEquals("b", queue.nextId)
        queue.repeatMode = PlaybackQueue.REPEAT_MODE_ONE
        assertEquals(AfterVideo.Replay, after(related = "x"))
    }

    @Test
    fun `Repeat All starts over, also with a single video`() {
        queue.repeatMode = PlaybackQueue.REPEAT_MODE_ALL
        play("ab", "b")
        assertEquals(AfterVideo.Play("a"), after(related = "x"))
        play("a", "a")
        assertEquals(AfterVideo.Replay, after(related = "x"))
    }

    @Test
    fun `Autoplay and repeating are remembered`() {
        queue.isAutoplayOn = false
        queue.repeatMode = PlaybackQueue.REPEAT_MODE_ONE
        val restarted = PlaybackQueue(settings = { settings })
        assertEquals(false, restarted.isAutoplayOn)
        assertEquals(PlaybackQueue.REPEAT_MODE_ONE, restarted.repeatMode)
    }

    @Test
    fun `the countdown ends with the next video, whether queued or related`() {
        AppSettings.AutoplayCountdown.write(settings, true)
        play("ab", "a")
        assertEquals(AfterVideo.CountDown, after(isVisible = true))
        assertEquals("b", queue.countdown.value)
        assertEquals("b", queue.endCountdown())
        assertNull(queue.endCountdown())
        queue.updateCurrent(item("b"))
        assertEquals(AfterVideo.CountDown, after(related = "x", isVisible = true))
        assertEquals("x", queue.endCountdown())
    }

    @Test
    fun `there is no countdown that nobody sees, that is off, or before nothing`() {
        play("ab", "a")
        assertEquals(AfterVideo.Play("b"), after(isVisible = true))
        AppSettings.AutoplayCountdown.write(settings, true)
        assertEquals(AfterVideo.Play("b"), after(isVisible = false))
        queue.updateCurrent(item("b"))
        assertEquals(AfterVideo.Stop, after(isVisible = true))
        assertNull(queue.countdown.value)
    }

    @Test
    fun `nothing follows a countdown that was cancelled or overtaken`() {
        AppSettings.AutoplayCountdown.write(settings, true)
        val ways =
            listOf<() -> Unit>(
                queue::cancelCountdown,
                { queue.updateCurrent(item("a")) },
                { queue.open(keepsQueue = true) },
                { queue.clear() },
            )
        for (cancel in ways) {
            play("ab", "a")
            after(isVisible = true)
            assertEquals("b", queue.countdown.value)
            cancel()
            assertNull(queue.endCountdown())
        }
    }

    @Test
    fun `a playlist is queued around the video it was opened with`() {
        load = {
            emit(items("ab"))
            emit(items("cd"))
        }
        queue.open(QueueSource.of("PL", "UC"))
        queue.updateCurrent(item("c"))
        assertEquals("abcd", shown)
        assertEquals("d", queue.nextId)
        assertEquals("b", queue.previousId)
        queue.updateCurrent(item("d"))
        assertEquals(listOf<QueueSource>(QueueSource.Playlist("PL")), loaded)
    }

    @Test
    fun `what wasn't loaded of a playlist follows its last loaded video, each video once`() {
        load = { emit(items("abcd")) }
        queue.replace(items("cab"))
        queue.open(QueueSource.of("PL"), keepsQueue = true)
        queue.updateCurrent(item("c"))
        assertEquals("cab", shown)
        queue.updateCurrent(item("b"))
        assertEquals("cabd", shown)
        assertEquals("d", queue.nextId)
    }

    @Test
    fun `nothing of an earlier playlist follows a video picked since`() {
        load = { emit(items("abcd")) }
        queue.replace(items("ab"))
        queue.open(QueueSource.of("PL"), keepsQueue = true)
        queue.updateCurrent(item("a"))
        queue.open(keepsPrevious = true)
        queue.updateCurrent(item("x"))
        assertEquals("ax", shown)
        assertNull(queue.nextId)
        assertEquals(emptyList<QueueSource>(), loaded)
    }

    @Test
    fun `a playlist that is still loading doesn't fill the next queue`() {
        val page = CompletableDeferred<List<StreamItem>>()
        load = { emit(page.await()) }
        queue.open(QueueSource.of("PL"))
        queue.updateCurrent(item("a"))
        play("xy", "x")
        page.complete(items("abc"))
        assertEquals("xy", shown)
    }

    @Test
    fun `a playlist that failed to load is tried again with the next video`() {
        load = { throw IOException("offline") }
        queue.open(QueueSource.of("PL"))
        queue.updateCurrent(item("a"))
        load = { emit(items("ab")) }
        queue.updateCurrent(item("a"))
        assertEquals("ab", shown)
    }

    @Test
    fun `adding a playlist tells when it fails, and keeps what was loaded`() {
        val errors = mutableListOf<String?>()
        load = {
            emit(items("bc"))
            throw IOException("offline")
        }
        play("a", "a")
        queue.addPlaylist("PL", PlaylistType.PUBLIC) {
            errors += it.message
        }
        assertEquals("abc", shown)
        assertEquals(listOf<String?>("offline"), errors)
    }
}
