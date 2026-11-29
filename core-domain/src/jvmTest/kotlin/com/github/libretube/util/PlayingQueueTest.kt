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
}
