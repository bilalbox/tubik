package com.github.libretube.util

import com.github.libretube.api.obj.StreamItem
import com.github.libretube.domain.DomainRuntime
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Test

class PlayingQueueTest {
    private var storedRepeatMode = PlayingQueue.REPEAT_MODE_OFF

    @Before
    fun setUp() {
        storedRepeatMode = PlayingQueue.REPEAT_MODE_OFF
        DomainRuntime.repeatModeReader = { storedRepeatMode }
        DomainRuntime.repeatModeWriter = { storedRepeatMode = it }
        PlayingQueue.clear()
    }

    @After
    fun tearDown() {
        PlayingQueue.clear()
    }

    private fun item(id: String) = StreamItem(url = id, title = "Video $id")

    @Test
    fun `adding again moves a video to the end unless skipping existing entries`() {
        val a = item("a")
        val b = item("b")
        val updated = item("/watch?v=a")
        PlayingQueue.add(a, b, updated, skipExisting = true)
        assertEquals(listOf(a, b), PlayingQueue.getStreams())
        PlayingQueue.updateCurrent(updated)
        assertEquals(0, PlayingQueue.currentIndex())
        PlayingQueue.add(updated, b.copy(title = " "))
        assertEquals(listOf(b, updated), PlayingQueue.getStreams())
        assertEquals(1, PlayingQueue.currentIndex())
        PlayingQueue.setStreams(listOf(a, b, updated))
        assertEquals(listOf(a, b), PlayingQueue.getStreams())
    }

    @Test
    fun `next and prev respect repeat mode off and all`() {
        val a = item("vidA")
        val b = item("vidB")
        PlayingQueue.add(a, b)
        PlayingQueue.updateCurrent(b)

        assertNull(PlayingQueue.getNext())
        assertEquals("vidA", PlayingQueue.getPrev())

        PlayingQueue.repeatMode = PlayingQueue.REPEAT_MODE_ALL
        assertEquals("vidA", PlayingQueue.getNext())

        PlayingQueue.updateCurrent(a)
        assertEquals("vidB", PlayingQueue.getPrev())
    }

    @Test
    fun `move, addAsNext, and clearAfterCurrent update queue order`() {
        val a = item("a")
        val b = item("b")
        val c = item("c")
        PlayingQueue.add(a, b)
        PlayingQueue.updateCurrent(a)
        PlayingQueue.addAsNext(c)

        assertEquals(listOf("a", "c", "b"), PlayingQueue.getStreams().map { it.url })

        PlayingQueue.move(2, 1)
        assertEquals(listOf("a", "b", "c"), PlayingQueue.getStreams().map { it.url })

        PlayingQueue.clearAfterCurrent()
        assertEquals(listOf("a"), PlayingQueue.getStreams().map { it.url })
    }

    @Test
    fun `play next works on empty and single item queues`() {
        val a = item("a")
        PlayingQueue.addAsNext(a)
        assertEquals(listOf(a), PlayingQueue.getStreams())
        PlayingQueue.addAsNext(a)
        assertEquals(listOf(a), PlayingQueue.getStreams())
    }

    @Test
    fun `play next moves the same video across URL and metadata changes`() {
        val b = item("b")
        val c = item("c")
        val updated = item("/watch?v=a").copy(title = "Updated")
        PlayingQueue.add(item("a"), b, c)
        PlayingQueue.updateCurrent(b)
        PlayingQueue.addAsNext(updated)
        PlayingQueue.addAsNext(item("/watch?v=b"))
        assertEquals(listOf(b, updated, c), PlayingQueue.getStreams())
        assertEquals("a", PlayingQueue.getNext())
    }

    @Test
    fun `clear after current keeps previous videos and handles empty queues`() {
        PlayingQueue.clearAfterCurrent()
        assertEquals(0, PlayingQueue.size())
        val a = item("a")
        val b = item("b")
        PlayingQueue.add(a, b, item("c"))
        PlayingQueue.updateCurrent(b)
        PlayingQueue.clearAfterCurrent()
        assertEquals(listOf(a, b), PlayingQueue.getStreams())
    }

    @Test
    fun `listeners see only the final trimmed queue and snapshots stay independent`() {
        val a = item("a")
        val b = item("b")
        PlayingQueue.add(a, b)
        PlayingQueue.updateCurrent(a)
        val before = PlayingQueue.getStreams()
        val snapshots = mutableListOf<List<StreamItem>>()
        val listener: () -> Unit = { snapshots.add(PlayingQueue.getStreams()) }
        PlayingQueue.addOnQueueChangedListener(listener)
        try {
            PlayingQueue.clearAfterCurrent()
            assertEquals(a, PlayingQueue.getCurrent())
            assertEquals(false, PlayingQueue.hasNext())
            assertEquals(false, PlayingQueue.hasPrev())
        } finally {
            PlayingQueue.removeOnQueueChangedListener(listener)
        }
        PlayingQueue.clear()
        assertEquals(listOf(a, b), before)
        assertEquals(listOf(listOf(a)), snapshots)
    }

    @Test
    fun `play next keeps distinct items without URLs and ignores the current item`() {
        val a = StreamItem(title = "First")
        val b = StreamItem(title = "Second")
        PlayingQueue.updateCurrent(a)
        PlayingQueue.addAsNext(b)
        PlayingQueue.addAsNext(a)
        assertEquals(listOf(a, b), PlayingQueue.getStreams())
        PlayingQueue.remove(1)
        assertEquals(listOf(a), PlayingQueue.getStreams())
    }
}
