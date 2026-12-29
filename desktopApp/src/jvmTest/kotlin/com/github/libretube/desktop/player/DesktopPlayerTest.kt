package com.github.libretube.desktop.player

import java.io.File
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class DesktopPlayerTest {
    private val syncTest = resource("media/sync-test.mp4")
    private val clipB = resource("media/clip-b.mp4")

    @Test
    fun `play seek switch item and end of stream on local clips`() {
        val ended = CopyOnWriteArrayList<String>()
        val endOfB = CountDownLatch(1)
        DesktopPlayer(
                engineFactory = { null },
                output = ClockOnlySink(),
                onItemEnded = {
                    ended += it.id
                    if (it.id == "b") endOfB.countDown()
                },
            )
            .use { player ->
                player.play(DesktopMediaItem.local(syncTest, id = "a", durationMs = 3_000))
                assertTrue(await(player) { it.positionMs > 200 || it.frame != null }, "started")
                assertNotNull(player.frame)
                assertEquals("a", player.currentItem?.id)

                player.seekTo(1_500)
                assertTrue(
                    await(player) { it.positionMs in 1_000..2_400 },
                    "seek landed near 1.5s (was ${player.positionMs})",
                )

                player.pause()
                val pausedAt = player.positionMs
                Thread.sleep(250)
                assertEquals("clock frozen while paused", pausedAt, player.positionMs)
                player.resume()

                player.play(
                    DesktopMediaItem.local(
                        clipB,
                        id = "b",
                        channelOptOut = true,
                        durationMs = 2_000,
                    ),
                )
                assertEquals("b", player.currentItem?.id)
                assertTrue(player.currentItem!!.channelOptOut)
                assertTrue(
                    await(player) { it.positionMs > 100 || it.frame != null },
                    "clip b started",
                )

                player.seekTo(1_600)
                assertTrue(
                    endOfB.await(12, TimeUnit.SECONDS),
                    "ended=$ended pos=${player.positionMs}",
                )
            }
        assertTrue(ended.contains("b"), "ended=$ended")
    }

    @Test
    fun `plays separate local video and audio files`() {
        // Hermetic stand-in for download layout: two paths, same muxed fixture content.
        val videoCopy =
            File.createTempFile("offline-video", ".mp4").also { syncTest.copyTo(it, true) }
        val audioCopy =
            File.createTempFile("offline-audio", ".mp4").also { syncTest.copyTo(it, true) }
        DesktopPlayer(engineFactory = { null }, output = ClockOnlySink()).use { player ->
            player.play(
                DesktopMediaItem.local(
                    video = videoCopy,
                    audio = audioCopy,
                    id = "pair",
                    title = "Offline pair",
                    durationMs = 3_000,
                ),
            )
            assertEquals("pair", player.currentItem?.id)
            assertEquals(videoCopy, player.currentItem?.localVideo)
            assertEquals(audioCopy, player.currentItem?.localAudio)
            assertTrue(
                await(player) { it.positionMs > 100 || it.frame != null },
                "adaptive local pair started",
            )
        }
    }

    @Test
    fun `a paused start shows the first picture and waits for play`() {
        DesktopPlayer(engineFactory = { null }, output = ClockOnlySink()).use { player ->
            player.play(DesktopMediaItem.local(syncTest, durationMs = 3_000), startPaused = true)
            assertFalse(player.isPlaying)
            assertTrue(await(player) { it.frame != null }, "first picture shown")
            Thread.sleep(200)
            assertEquals(0L, player.positionMs)

            player.resume()
            assertTrue(await(player) { it.positionMs > 100 }, "plays after resume")
        }
    }

    @Test
    fun `the next video starts at its beginning and not at the time played before it`() {
        DesktopPlayer(engineFactory = { null }, output = ClockOnlySink()).use { player ->
            player.play(DesktopMediaItem.local(syncTest, id = "a", durationMs = 3_000))
            assertTrue(await(player) { it.positionMs > 1_200 }, "item a played for a while")

            player.play(DesktopMediaItem.local(clipB, id = "b", durationMs = 2_000))

            assertTrue(await(player) { it.positionMs > 0 }, "item b started")
            assertTrue(player.positionMs < 600, "item b began at ${player.positionMs} ms")
        }
    }

    @Test
    fun `plays local audio-only without a video frame`() {
        val ended = CountDownLatch(1)
        DesktopPlayer(
                engineFactory = { null },
                output = ClockOnlySink(),
                onItemEnded = { if (it.id == "audio") ended.countDown() },
            )
            .use { player ->
                player.play(
                    DesktopMediaItem.localAudio(
                        file = syncTest,
                        id = "audio",
                        title = "Audio only",
                        durationMs = 3_000,
                    ),
                )
                assertEquals("audio", player.currentItem?.id)
                assertTrue(player.currentItem!!.isAudioOnly)
                assertEquals(null, player.frame)
                assertEquals(0, player.frameWidth)
                assertEquals(0, player.frameHeight)
                assertTrue(await(player) { it.positionMs > 100 }, "audio clock advanced")
                assertEquals(null, player.frame)

                player.seekTo(2_500)
                assertTrue(
                    ended.await(12, TimeUnit.SECONDS),
                    "audio ended pos=${player.positionMs}",
                )
            }
    }

    @Test
    fun `lazy sink is not created until playback starts`() {
        var created = 0
        val sink =
            LazyPcmSink({
                created++
                ClockOnlySink()
            })
        DesktopPlayer(engineFactory = { null }, output = sink).use { player ->
            assertEquals(0, created)
            player.play(DesktopMediaItem.local(syncTest, id = "lazy", durationMs = 3_000))
            assertTrue(await(player) { it.positionMs > 100 }, "started")
            assertEquals(1, created)
        }
    }

    @Test
    fun `music removal engine is reused across items`() {
        var engineCreations = 0
        val player =
            DesktopPlayer(
                engineFactory = {
                    engineCreations++
                    null
                },
                output = ClockOnlySink(),
            )
        player.use {
            it.enableMusicRemoval(true)
            it.play(DesktopMediaItem.local(syncTest, id = "a", durationMs = 3_000))
            assertTrue(await(it) { p -> p.positionMs > 100 }, "item a started")
            it.play(DesktopMediaItem.local(clipB, id = "b", durationMs = 2_000))
            assertTrue(await(it) { p -> p.positionMs > 50 }, "item b started")
            assertEquals(1, engineCreations)
        }
    }

    private fun await(
        player: DesktopPlayer,
        timeoutMs: Long = 5_000,
        condition: (DesktopPlayer) -> Boolean,
    ): Boolean {
        val deadline = System.currentTimeMillis() + timeoutMs
        while (System.currentTimeMillis() < deadline) {
            if (condition(player)) return true
            Thread.sleep(20)
        }
        return condition(player)
    }

    private fun assertTrue(condition: Boolean, message: String) {
        assertTrue(message, condition)
    }

    private fun resource(path: String): File {
        val url = requireNotNull(javaClass.classLoader.getResource(path)) { "missing $path" }
        return File(url.toURI())
    }
}
