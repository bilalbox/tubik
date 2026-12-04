package com.github.libretube.domain

import com.github.libretube.api.obj.Segment
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class SponsorBlockSegmentsTest {
    private val sponsor = segment(category = "sponsor", start = 10f, end = 20f)
    private val highlight =
        segment(category = SponsorBlock.HIGHLIGHT_CATEGORY, start = 30f, end = 31f)

    @Test
    fun `current skippable ignores highlight and end guard`() {
        assertEquals(
            sponsor,
            SponsorBlockSegments.currentSkippable(15_000, listOf(sponsor, highlight)),
        )
        assertNull(SponsorBlockSegments.currentSkippable(19_500, listOf(sponsor)))
        assertNull(SponsorBlockSegments.currentSkippable(30_500, listOf(highlight)))
        assertNull(SponsorBlockSegments.currentSkippable(5_000, listOf(sponsor)))
    }

    @Test
    fun `next boundary is the soonest start or end`() {
        assertEquals(10_000L, SponsorBlockSegments.nextBoundaryMs(0, listOf(sponsor)))
        assertEquals(20_000L, SponsorBlockSegments.nextBoundaryMs(12_000, listOf(sponsor)))
        assertNull(SponsorBlockSegments.nextBoundaryMs(25_000, listOf(sponsor)))
        assertNull(SponsorBlockSegments.nextBoundaryMs(0, listOf(highlight)))
    }

    private fun segment(category: String, start: Float, end: Float) =
        Segment(
            uuid = "u",
            actionType = "skip",
            category = category,
            locked = 0,
            segment = listOf(start, end),
            videoDuration = 100.0,
            votes = 1,
        )
}
