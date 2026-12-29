package com.github.libretube.services

import com.github.libretube.api.obj.StreamItem
import com.github.libretube.data.settings.InMemorySettingsStore
import com.github.libretube.domain.PlaybackQueue
import com.github.libretube.domain.settings.AppSettings
import org.junit.Assert.assertEquals
import org.junit.Test

class ServiceQueueTest {
    private val settings = InMemorySettingsStore()
    private val queue = PlaybackQueue(settings = { settings }, canPlayRelated = { it })
    private val events = mutableListOf<String>()
    private var isAudioOnly = false
    private val service =
        ServiceQueue(queue, { isAudioOnly }, { events += "play $it" }, { events += "replay" })

    private fun item(id: String) = StreamItem(url = id, title = id, duration = 60)

    private fun play(vararg ids: String) {
        queue.replace(ids.map(::item))
        service.setCurrent(item(ids.first()))
        events.clear()
    }

    @Test
    fun `the next video plays once the countdown is over`() {
        AppSettings.AutoplayCountdown.write(settings, true)
        play("a", "b")
        service.setVisible(true)
        service.onVideoEnded(emptyList())
        assertEquals(emptyList<String>(), events)
        service.endCountdown()
        service.endCountdown()
        assertEquals(listOf("play b"), events)
    }

    @Test
    fun `turning the screen off or going on without a picture ends the countdown at once`() {
        AppSettings.AutoplayCountdown.write(settings, true)
        play("a", "b")
        service.setVisible(true)
        service.onVideoEnded(emptyList())
        service.setVisible(false)
        assertEquals(listOf("play b"), events)

        play("a", "b")
        service.setVisible(true)
        service.onVideoEnded(emptyList())
        isAudioOnly = true
        service.onPictureChanged()
        assertEquals(listOf("play b"), events)
    }

    @Test
    fun `without a picture the next video doesn't wait`() {
        AppSettings.AutoplayCountdown.write(settings, true)
        play("a", "b")
        service.onVideoEnded(emptyList())
        isAudioOnly = true
        service.setVisible(true)
        service.onVideoEnded(emptyList())
        assertEquals(listOf("play b", "play b"), events)
    }

    @Test
    fun `a related video or the same one can follow`() {
        play("a")
        service.onVideoEnded(listOf(item("x")))
        queue.repeatMode = PlaybackQueue.REPEAT_MODE_ONE
        service.onVideoEnded(listOf(item("x")))
        assertEquals(listOf("play x", "replay"), events)
    }

    @Test
    fun `a service only clears the queue it plays`() {
        play("a", "b")
        queue.replace(listOf(item("c")))
        service.clear()
        assertEquals(1, queue.streams.size)
        service.onStarted()
        service.clear()
        assertEquals(0, queue.streams.size)
    }
}
