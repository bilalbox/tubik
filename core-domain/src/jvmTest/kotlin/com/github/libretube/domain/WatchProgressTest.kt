package com.github.libretube.domain

import com.github.libretube.api.obj.StreamItem
import com.github.libretube.api.obj.WatchHistoryEntry
import com.github.libretube.api.obj.WatchHistoryEntryMetadata
import com.github.libretube.data.settings.InMemorySettingsStore
import com.github.libretube.domain.settings.AppSettings
import com.github.libretube.repo.UserDataRepository
import java.lang.reflect.Proxy
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class WatchProgressTest {
    private val settings = InMemorySettingsStore()
    private val dispatcher = UnconfinedTestDispatcher()
    private val history = mutableListOf<WatchHistoryEntry>()
    private val saved = mutableListOf<WatchHistoryEntryMetadata>()
    private val positions = mutableMapOf<String, Long>()
    private val progress =
        WatchProgress(CoroutineScope(dispatcher), { settings }, dispatcher) { userData }
    private val item = StreamItem(url = "v1", title = "Clip", duration = 600L)

    private val userData =
        Proxy.newProxyInstance(
            javaClass.classLoader,
            arrayOf(UserDataRepository::class.java),
        ) { _, method, args ->
            when (method.name) {
                "addToWatchHistory" -> history += args[0] as WatchHistoryEntry
                "updateWatchHistoryEntry" -> saved += args[0] as WatchHistoryEntryMetadata
                "getWatchPosition" -> return@newProxyInstance positions[args[0]]
                else -> error(method.name)
            }
        } as UserDataRepository

    private fun at(positionMs: Long, audioOnly: Boolean = false, durationMs: Long = 600_000L) =
        PlaybackPosition("v1", positionMs, durationMs, audioOnly)

    @Test
    fun `no position is saved while remembering them is off, even with the history on`() {
        AppSettings.WatchPositions.write(settings, "never")

        progress.recordStart(item, positionMs = 90_000L, audioOnly = false)
        progress.save(at(90_000L))
        progress.saveBlocking(at(90_000L))

        assertEquals("v1", history.single().metadata.videoId)
        assertNull(history.single().metadata.positionMillis)
        assertTrue(saved.isEmpty())
    }

    @Test
    fun `nothing is added while the history is off, but positions are still saved`() {
        AppSettings.WatchHistory.write(settings, false)

        progress.recordStart(item, positionMs = 90_000L, audioOnly = false)
        progress.save(at(90_000L))

        assertTrue(history.isEmpty())
        assertEquals(90_000L, saved.single().positionMillis)
    }

    @Test
    fun `positions can be remembered for only audio or only videos`() {
        AppSettings.WatchPositions.write(settings, "audio")
        progress.save(at(1_000L, audioOnly = false))
        progress.save(at(2_000L, audioOnly = true))
        AppSettings.WatchPositions.write(settings, "videos")
        progress.save(at(3_000L, audioOnly = false))
        progress.save(at(4_000L, audioOnly = true))

        assertEquals(listOf(2_000L, 3_000L), saved.map { it.positionMillis })
    }

    @Test
    fun `unknown times are not saved and the end counts as watched`() {
        progress.save(at(0L))
        progress.save(at(5_000L, durationMs = Long.MIN_VALUE + 1))
        assertTrue(saved.isEmpty())

        progress.save(at(600_000L))
        assertTrue(saved.single().finished)
    }

    @Test
    fun `a video continues where it stopped unless it was watched`() = runTest {
        suspend fun resume(duration: Long?) = progress.resumePositionMs("v1", duration, false)

        assertEquals("new", 0L, resume(600L))
        positions["v1"] = 90_000L
        assertEquals(90_000L, resume(600L))
        assertEquals("unknown length", 90_000L, resume(null))
        assertEquals("live", 0L, resume(0L))
        positions["v1"] = 595_000L
        assertEquals("watched", 0L, resume(600L))

        positions["v1"] = 90_000L
        AppSettings.WatchPositions.write(settings, "never")
        assertEquals("off", 0L, resume(600L))
    }

    @Test
    fun `positions are saved every 15 seconds while something plays`() = runTest {
        var playing: PlaybackPosition? = at(1_000L)
        backgroundScope.launch { progress.keepSaving { playing } }

        advanceTimeBy(14_999L)
        assertTrue(saved.isEmpty())
        advanceTimeBy(2L)
        assertEquals(listOf(1_000L), saved.map { it.positionMillis })

        playing = null
        advanceTimeBy(30_000L)
        assertEquals(1, saved.size)
        playing = at(9_000L)
        advanceTimeBy(15_000L)
        assertEquals(listOf(1_000L, 9_000L), saved.map { it.positionMillis })
    }
}
