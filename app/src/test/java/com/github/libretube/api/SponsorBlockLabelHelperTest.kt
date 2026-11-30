package com.github.libretube.api

import com.github.libretube.api.obj.VideoLabelData
import java.io.IOException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class SponsorBlockLabelHelperTest {
    private var requests = 0

    @Before fun setUp() = SponsorBlockLabelHelper.clearCache()

    private fun labels(answer: () -> List<VideoLabelData>) = runBlocking {
        SponsorBlockLabelHelper.getVideoLabels("video") {
            requests++
            answer()
        }
    }

    @Test
    fun `no label is remembered`() {
        val other = VideoLabelData(videoID = "other", segments = emptyList())
        repeat(2) { assertNull(labels { listOf(other) }) }
        assertEquals(1, requests)
    }

    @Test
    fun `a label is remembered`() {
        val label = VideoLabelData(videoID = "video", segments = emptyList())
        repeat(2) { assertEquals(label, labels { listOf(label) }) }
        assertEquals(1, requests)
    }

    @Test
    fun `a failed request is tried again`() {
        val label = VideoLabelData(videoID = "video", segments = emptyList())
        assertNull(labels { throw IOException() })
        assertEquals(label, labels { listOf(label) })
    }

    @Test
    fun `cancellation is passed on`() {
        assertThrows(CancellationException::class.java) {
            labels { throw CancellationException("recycled") }
        }
    }
}
