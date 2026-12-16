package com.github.libretube.player

import com.github.libretube.player.SyncDriftDetector.Disturbance
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Synthetic one-second traces replayed through the observation-only drift detector. */
class SyncDriftDetectorTest {
    /** A detector already past startup settling, in generation 1. */
    private fun settled(): SyncDriftDetector =
        SyncDriftDetector().apply { repeat(3) { observe(0L, 1L) } }

    private fun SyncDriftDetector.replay(vararg offsetsMs: Long): List<Boolean> = offsetsMs.map {
        observe(it, 1L)
    }

    @Test
    fun `three consecutive same-sign offsets beyond 250 ms flag the reported lead`() {
        val d = settled()
        assertEquals(listOf(false, false, true), d.replay(1_500, 1_800, 2_100))
        assertEquals(1, d.flaggedSign)
    }

    @Test
    fun `a persistent lag flags with the opposite sign`() {
        val d = settled()
        d.replay(-300, -300, -300)
        assertTrue(d.isFlagged)
        assertEquals(-1, d.flaggedSign)
    }

    @Test
    fun `isolated spikes never flag`() {
        val d = settled()
        val flags = d.replay(900, 0, 0, 1_200, 30, 260, 260, 40, 2_000, 2_000, 10)
        assertFalse(flags.any { it })
    }

    @Test
    fun `sign reversals restart the streak`() {
        val d = settled()
        assertFalse(d.replay(400, -400, 400, -400, 400).any { it })
        assertTrue(d.replay(400, 400).last())
    }

    @Test
    fun `exactly 250 ms is not beyond the threshold`() {
        val d = settled()
        assertFalse(d.replay(250, 250, 250, 250).any { it })
    }

    @Test
    fun `the flag clears only below 80 ms`() {
        val d = settled()
        d.replay(600, 600, 600)
        assertEquals(listOf(true, true, true, false), d.replay(200, 120, 80, 79))
        assertEquals(0, d.flaggedSign)
        // After the reset a new episode needs a full streak again.
        assertEquals(listOf(false, false, true), d.replay(300, 300, 300))
    }

    @Test
    fun `startup observations are ignored until settled`() {
        val d = SyncDriftDetector()
        val flags = (1..5).map { d.observe(2_000L, 7L) }
        // Generation change on first sight, two settling observations, then a 3-long streak.
        assertEquals(listOf(false, false, false, false, false), flags)
        assertTrue(d.observe(2_000L, 7L))
    }

    @Test
    fun `a seek drops the flag and ignores the next observations`() {
        val d = settled()
        d.replay(1_000, 1_000, 1_000)
        assertTrue(d.isFlagged)
        d.disturb(Disturbance.SEEK)
        assertFalse(d.isFlagged)
        // Two settling observations, then a fresh streak of three.
        assertEquals(listOf(false, false, false, false, true), d.replay(900, 900, 900, 900, 900))
    }

    @Test
    fun `pause, rebuffer, skips and route changes break a streak`() {
        for (kind in
            listOf(
                Disturbance.PAUSE,
                Disturbance.REBUFFER,
                Disturbance.INTENTIONAL_SKIP,
                Disturbance.ROUTE_CHANGE,
                Disturbance.STARTUP,
            )) {
            val d = settled()
            d.replay(500, 500)
            d.disturb(kind)
            assertFalse(kind.name, d.replay(500, 500, 500, 500).any { it })
        }
    }

    @Test
    fun `stale generations and invalid clocks count as disturbances`() {
        val d = settled()
        d.replay(500, 500)
        assertFalse(d.observe(500L, 2L)) // a new generation: unsettled again
        assertEquals(Disturbance.GENERATION_CHANGE, d.lastDisturbance)
        assertFalse(d.observe(null, 2L))
        assertEquals(Disturbance.INVALID_CLOCK, d.lastDisturbance)
        assertFalse(d.observe(500L, 2L))
        assertFalse(d.observe(500L, 2L))
        assertFalse(d.observe(500L, 1L)) // a late observation from the old generation
    }

    @Test(expected = IllegalArgumentException::class)
    fun `the reset level must be below the threshold`() {
        SyncDriftDetector(thresholdMs = 100L, resetBelowMs = 100L)
    }
}
