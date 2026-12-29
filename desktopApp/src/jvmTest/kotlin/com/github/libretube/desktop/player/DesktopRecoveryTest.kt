package com.github.libretube.desktop.player

import com.github.libretube.domain.PlaybackQueue
import com.github.libretube.domain.settings.AppSettings
import com.github.libretube.shared.ui.app.PlayRequest
import java.io.IOException
import java.util.concurrent.CountDownLatch
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** What the window does about a stream that was lost. */
class DesktopRecoveryTest : DesktopPlaybackFixture() {
    @Test
    fun `a lost stream is opened again once at the same time, then it is up to the user`() {
        start()
        lose(atMs = 90_000L)
        awaitPlays(2)
        assertEquals("one" to 90_000L, engine.played.last())
        assertTrue(engine.isPlaying)
        // nothing pops up and nothing is asked
        assertEquals(listOf("opening"), notices)

        lose(atMs = 95_000L)
        assertEquals(2, engine.played.size)
        assertEquals(listOf("opening", "lost"), notices)

        coordinator.resumeOrReplay()
        awaitPlays(3)
        assertEquals("one" to 95_000L, engine.played.last())
        assertTrue(failures.isEmpty())
    }

    @Test
    fun `a paused video stays paused when it is opened again`() {
        start()
        engine.pause()
        lose(atMs = 90_000L, wasPlaying = false)
        awaitPlays(2)
        assertFalse(engine.isPlaying)
    }

    @Test
    fun `without a connection the video stays open for another try`() {
        start()
        offline = IOException("offline")
        lose(atMs = 90_000L)
        waitUntil { "lost" in notices }
        coordinator.resumeOrReplay()
        waitUntil { notices.count { it == "lost" } == 2 }
        assertTrue(failures.isEmpty())
        assertEquals("one", engine.currentItem?.id)

        offline = null
        coordinator.resumeOrReplay()
        awaitPlays(2)
        assertEquals("one" to 90_000L, engine.played.last())
    }

    @Test
    fun `the user can try again even if the engine has nothing left`() {
        start()
        engine.playFailure = IOException("HTTP 403")
        lose(atMs = 90_000L)
        waitUntil { "lost" in notices }
        assertEquals(null, engine.currentItem)
        assertTrue(failures.isEmpty())

        engine.playFailure = null
        coordinator.resumeOrReplay()
        awaitPlays(2)
        assertEquals("one" to 90_000L, engine.played.last())
    }

    @Test
    fun `a video whose link is refused from the start is opened again where it was left`() {
        positions["one"] = 90_000L
        engine.playFailure = IOException("HTTP 403")
        engine.playFailuresLeft = 1
        coordinator.play(PlayRequest("one", audioOnly = true))
        awaitPlays(1)
        assertEquals("one" to 90_000L, engine.played.last())
        assertEquals(true, engine.currentItem?.isAudioOnly)
        assertEquals(listOf("opening"), notices)
        assertTrue(failures.isEmpty())
    }

    @Test
    fun `a video refused twice from the start stays open for another try`() {
        engine.playFailure = IOException("HTTP 403")
        engine.playFailuresLeft = 2
        coordinator.play(PlayRequest("one", timestampSeconds = 30))
        waitUntil { "lost" in notices }
        assertEquals(0, engine.playFailuresLeft)
        assertTrue(engine.played.isEmpty())
        assertTrue(coordinator.waitsForRetry)
        assertTrue(failures.isEmpty())

        coordinator.resumeOrReplay()
        awaitPlays(1)
        assertEquals("one" to 30_000L, engine.played.last())
        assertFalse(coordinator.waitsForRetry)
    }

    @Test
    fun `a refused video keeps its queue and waits if it isn't to play by itself`() {
        AppSettings.PlayAutomatically.write(settings, false)
        PlaybackQueue.instance.replace(listOf(queueItem("one"), queueItem("two")))
        engine.playFailure = IOException("HTTP 403")
        engine.playFailuresLeft = 1
        coordinator.playQueued("one")
        awaitPlays(1)
        assertFalse(engine.isPlaying)
        assertEquals("two", PlaybackQueue.instance.nextId)
    }

    @Test
    fun `a video whose renewed link is refused as well goes on through HLS`() {
        hls = "https://example.test/list"
        engine.playFailure = IOException("HTTP 403")
        engine.playFailuresLeft = 1
        // as the engine does when it reads a refused link
        engine.beforePlay = { recovery.beginRenewal() }
        coordinator.play(PlayRequest("one", timestampSeconds = 30))
        awaitPlays(1)
        assertEquals("one" to 30_000L, engine.played.last())
        assertEquals("https://example.test/720p", engine.currentItem?.hlsVideo?.url)
        assertEquals("https://example.test/sound", engine.currentItem?.hls?.url)

        // another quality doesn't go back to the refused links
        engine.beforePlay = {}
        coordinator.switchQuality(480)
        awaitPlays(2)
        assertEquals("https://example.test/480p", engine.currentItem?.hlsVideo?.url)

        // the next video has links of its own
        coordinator.play(PlayRequest("two"))
        awaitPlays(3)
        assertEquals("https://example.test/two.mp4", engine.currentItem?.video?.url)
        assertEquals(null, engine.currentItem?.hls)
    }

    @Test
    fun `a lost connection doesn't give up the direct links`() {
        hls = "https://example.test/list"
        start()
        lose(atMs = 90_000L)
        awaitPlays(2)
        assertEquals("https://example.test/one.mp4", engine.currentItem?.video?.url)
    }

    @Test
    fun `a broken download is not opened again`() {
        download("one")
        engine.playFailure = IOException("moov atom not found")
        coordinator.play(PlayRequest("one", preferOffline = true))
        waitUntil { failures.isNotEmpty() }
        assertEquals(1, failures.size)
        assertEquals(Int.MAX_VALUE - 1, engine.playFailuresLeft)
        assertFalse("lost" in notices)
    }

    @Test
    fun `a video that can't be played anymore is not a lost connection`() {
        start()
        offline = IllegalStateException("Channel is not in Allowed Channels")
        lose(atMs = 90_000L)
        waitUntil { failures.isNotEmpty() }
        assertEquals(1, failures.size)
        assertFalse("lost" in notices)
    }

    @Test
    fun `a loss doesn't count against the next video`() {
        start()
        lose(atMs = 90_000L)
        awaitPlays(2)
        coordinator.play(PlayRequest("two"))
        awaitPlays(3)
        lose(atMs = 10_000L)
        awaitPlays(4)
        assertEquals("two" to 10_000L, engine.played.last())
        assertFalse("lost" in notices)
    }

    @Test
    fun `a report about a stream that was replaced by now is ignored`() {
        start()
        runBlocking { coordinator.onStreamLost(wasPlaying = true) }
        assertEquals(1, engine.played.size)
        assertFalse("lost" in notices)
    }

    @Test
    fun `a loss doesn't open the video again after the player was closed`() {
        start()
        val stops = CountDownLatch(1)
        engine.beforeStop = { stops.await() }
        coordinator.stopAndSave()
        lose(atMs = 90_000L)
        stops.countDown()
        waitUntil { engine.stopped }
        assertEquals(1, history.size)
        assertEquals(1, engine.played.size)
        assertFalse("lost" in notices)
    }

    @Test
    fun `a loss doesn't get in the way of the video that was picked next`() {
        start()
        val loads = CompletableDeferred<Unit>()
        beforeLoad = { if (it != "one") loads.await() }
        coordinator.play(PlayRequest("two"))
        engine.streamFailed = true
        val report = scope.launch { coordinator.onStreamLost(wasPlaying = true) }
        coordinator.play(PlayRequest("three"))
        loads.complete(Unit)
        waitUntil { report.isCompleted && engine.currentItem?.id == "three" }
        assertEquals(listOf("one", "three"), engine.played.map { it.first })
    }

    private fun start() {
        coordinator.play(PlayRequest("one"))
        awaitPlays(1)
    }

    /** As the engine does it: it pauses, and tells whether it was playing. */
    private fun lose(atMs: Long, wasPlaying: Boolean = true) {
        engine.positionMs = atMs
        engine.streamFailed = true
        engine.isPlaying = false
        runBlocking { coordinator.onStreamLost(wasPlaying) }
    }
}
