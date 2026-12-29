package com.github.libretube.desktop.player

import com.github.libretube.api.obj.Segment
import com.github.libretube.domain.SegmentSource
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class DesktopSponsorBlockTest {
    private val seeks = mutableListOf<Long>()
    private val labels = mutableListOf<String?>()
    private val asked = mutableListOf<String>()
    private var saved = emptyList<Segment>()
    private var fetch: suspend (String) -> List<Segment> = { listOf(segment(5f, 12f)) }

    private fun segment(start: Float, end: Float, type: String = Segment.TYPE_SKIP) =
        Segment(
            uuid = "$type$start",
            actionType = type,
            category = "sponsor",
            locked = 0,
            segment = listOf(start, end),
            videoDuration = 60.0,
            votes = 1,
        )

    private fun TestScope.sponsorBlock() =
        DesktopSponsorBlock(
            scope = this,
            source =
                SegmentSource(
                    io = UnconfinedTestDispatcher(testScheduler),
                    saved = { saved },
                    fetch = {
                        asked += it
                        fetch(it)
                    },
                ),
            seekTo = { seeks += it },
            onChanged = { labels += it.label },
        )

    @Test
    fun `offers skip inside a segment and seeks to its end`() = runTest {
        val sponsor = sponsorBlock()
        sponsor.load("video", isDownload = false)
        advanceUntilIdle()
        sponsor.sync(7_000)
        assertTrue(sponsor.canSkip)
        sponsor.skip()
        assertEquals(listOf(12_000L), seeks)
        assertFalse(sponsor.canSkip)
        sponsor.skip()
        assertEquals(1, seeks.size)
    }

    @Test
    fun `the switch is on again with the next video`() = runTest {
        val sponsor = sponsorBlock()
        sponsor.load("video", isDownload = false)
        advanceUntilIdle()
        sponsor.sync(7_000)
        sponsor.toggle()
        assertFalse(sponsor.canSkip)
        sponsor.sync(7_000)
        assertFalse(sponsor.canSkip)
        // such as in another quality
        sponsor.load("video", isDownload = false)
        advanceUntilIdle()
        assertEquals(false, sponsor.segments.switch)
        sponsor.load("next", isDownload = false)
        advanceUntilIdle()
        sponsor.sync(7_000)
        assertTrue(sponsor.canSkip)
    }

    @Test
    fun `a download uses the segments saved with it`() = runTest {
        saved = listOf(segment(20f, 30f))
        val sponsor = sponsorBlock()
        sponsor.load("video", isDownload = true)
        advanceUntilIdle()
        sponsor.sync(25_000)
        assertTrue(sponsor.canSkip)
        assertEquals(emptyList<String>(), asked)
    }

    @Test
    fun `nothing of the previous video is left while the next one loads`() = runTest {
        val gate = CompletableDeferred<Unit>()
        fetch = { id ->
            if (id == "slow") gate.await()
            listOf(segment(5f, 12f), segment(0f, 0f, Segment.TYPE_FULL))
        }
        val sponsor = sponsorBlock()
        sponsor.load("video", isDownload = false)
        advanceUntilIdle()
        assertEquals("sponsor", labels.last())
        sponsor.load("slow", isDownload = false)
        advanceUntilIdle()
        sponsor.sync(7_000)
        assertFalse(sponsor.canSkip)
        assertNull(sponsor.segments.switch)
        assertNull(labels.last())
        sponsor.clear()
        gate.complete(Unit)
        advanceUntilIdle()
        assertTrue(sponsor.segments.ranges.isEmpty())
    }
}
