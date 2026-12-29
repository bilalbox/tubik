package com.github.libretube.domain

import com.github.libretube.api.obj.Segment
import java.io.IOException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class SkipSegmentsTest {
    private val sponsor = segment("sponsor", 10f, 20f)
    private val highlight = segment("poi_highlight", 30f, 30f, Segment.TYPE_HIGHLIGHT)
    private val whole = segment("selfpromo", 0f, 0f, Segment.TYPE_FULL)

    private fun segment(
        category: String,
        start: Float,
        end: Float,
        type: String = Segment.TYPE_SKIP,
    ) =
        Segment(
            uuid = "$category$start",
            actionType = type,
            category = category,
            locked = 0,
            segment = listOf(start, end),
            videoDuration = 100.0,
            votes = 1,
        )

    private fun of(vararg segments: Segment) = SkipSegments("video", segments.toList())

    @Test
    fun `Skip leads to the end of the segment, unless almost nothing is left of it`() {
        val segments = of(highlight, sponsor)
        assertNull(segments.skipTarget(9_999))
        assertEquals(20_000L, segments.skipTarget(10_000))
        assertEquals(20_000L, segments.skipTarget(18_999))
        assertNull(segments.skipTarget(19_000))
        assertNull(segments.skipTarget(20_000))
        assertNull(segments.toggled().skipTarget(15_000))
    }

    @Test
    fun `only segments to skip can be skipped`() {
        val others =
            of(
                highlight,
                whole,
                segment("filler", 5f, 50f, "mute"),
                segment("sponsor", 5f, 50f, "chapter"),
            )
        for (second in 0L..60L) assertNull(others.skipTarget(second * 1000))
        assertNull(others.nextChange(0))
        assertNull(others.shortened(100_000))
        assertNull(others.switch)
        assertTrue(others.ranges.isEmpty())
        assertEquals("selfpromo", others.label)
        assertEquals(30_000L, others.highlightMillis)
    }

    @Test
    fun `the next change is the soonest start or end`() {
        val segments = of(segment("outro", 40f, 50f), sponsor)
        assertEquals(10_000L, segments.nextChange(0))
        assertEquals(20_000L, segments.nextChange(12_000))
        assertEquals(40_000L, segments.nextChange(20_000))
        assertNull(segments.nextChange(50_000))
    }

    @Test
    fun `the time without segments counts overlapping ones once`() {
        assertEquals(90_000L, of(sponsor).shortened(100_000))
        val overlapping = of(segment("intro", 15f, 25f), sponsor, segment("filler", 12f, 13f))
        assertEquals(85_000L, overlapping.shortened(100_000))
        assertEquals(10_000L, of(sponsor).shortened(15_000))
        assertNull(of().shortened(100_000))
    }

    @Test
    fun `the switch is on again with a new video, but not when the same one is loaded again`() {
        val off = of(sponsor).toggled()
        assertEquals(false, off.switch)
        assertEquals(off, off.forVideo("video"))
        assertFalse(off.loaded(listOf(sponsor)).isOn)
        val next = off.forVideo("next")
        assertTrue(next.isOn && next.ranges.isEmpty())
        assertEquals(true, next.loaded(listOf(sponsor)).switch)
    }

    @Test
    fun `a download uses its saved segments, and asks the server only if it has none`() = runTest {
        val asked = mutableListOf<String>()
        var saved = listOf(sponsor)
        val source =
            SegmentSource(
                saved = { saved },
                fetch = {
                    asked += it
                    listOf(highlight)
                },
            )
        assertEquals(listOf(sponsor), source.load("a", isDownload = true))
        assertEquals(emptyList<String>(), asked)
        assertEquals(listOf(highlight), source.load("b", isDownload = false))
        saved = emptyList()
        assertEquals(listOf(highlight), source.load("c", isDownload = true))
        assertEquals(listOf("b", "c"), asked)
    }

    @Test
    fun `without a database or a server there are no segments`() = runTest {
        val broken =
            SegmentSource(saved = { throw IOException("disk") }, fetch = { throw IOException() })
        assertEquals(emptyList<Segment>(), broken.load("a", isDownload = true))
        val offline = SegmentSource(saved = { throw IOException() }, fetch = { listOf(sponsor) })
        assertEquals(listOf(sponsor), offline.load("a", isDownload = true))
    }

    @Test
    fun `a cancelled request isn't mistaken for a video without segments`() {
        val source = SegmentSource(fetch = { throw CancellationException("next video") })
        assertThrows(CancellationException::class.java) {
            runBlocking { source.load("a", isDownload = false) }
        }
    }
}
