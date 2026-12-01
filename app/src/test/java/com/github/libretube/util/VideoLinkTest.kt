package com.github.libretube.util

import androidx.core.net.toUri
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class VideoLinkTest {
    private fun of(url: String) = VideoLink.of(url.toUri(), "current")

    @Test
    fun `a time of the current video is sought`() {
        assertEquals(VideoLink.Seek(83), of("https://www.youtube.com/watch?v=current&t=83"))
        assertEquals(VideoLink.Seek(83), of("https://youtu.be/current?t=83"))
        assertEquals(VideoLink.Nowhere, of("https://youtu.be/current"))
    }

    @Test
    fun `other videos are played here, where the Allowlist applies`() {
        listOf(
                "https://www.youtube.com/watch?v=other",
                "https://m.youtube.com/watch?v=other&t=5",
                "https://youtu.be/other?t=5",
                "https://piped.video/watch?v=other",
            )
            .forEach { assertEquals(it, VideoLink.Play("other"), of(it)) }
    }

    @Test
    fun `anything else is opened outside`() {
        val url = "https://a.example/watch?v=other"
        assertEquals(VideoLink.Outside(url.toUri()), of(url))
    }
}
