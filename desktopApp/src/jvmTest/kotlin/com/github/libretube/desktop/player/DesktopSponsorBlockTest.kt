package com.github.libretube.desktop.player

import com.github.libretube.api.obj.Segment
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class DesktopSponsorBlockTest {
    @Test
    fun `offers skip inside a segment and seeks to its end`() = runTest {
        val seeks = mutableListOf<Long>()
        val sponsor =
            DesktopSponsorBlock(
                scope = this,
                seekTo = { seeks += it },
                io = UnconfinedTestDispatcher(testScheduler),
                segmentsOf = {
                    listOf(
                        Segment(
                            uuid = "s",
                            actionType = "skip",
                            category = "sponsor",
                            locked = 0,
                            segment = listOf(5f, 12f),
                            videoDuration = 60.0,
                            votes = 1,
                        ),
                    )
                },
            )
        sponsor.load("vid")
        testScheduler.advanceUntilIdle()
        sponsor.sync(7_000)
        assertTrue(sponsor.canSkip)
        sponsor.skip()
        assertEquals(listOf(12_000L), seeks)
        assertFalse(sponsor.canSkip)

        sponsor.toggleSkipEnabled()
        sponsor.sync(7_000)
        assertFalse(sponsor.canSkip)
    }
}
