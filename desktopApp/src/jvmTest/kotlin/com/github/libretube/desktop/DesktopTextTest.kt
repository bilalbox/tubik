package com.github.libretube.desktop

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class DesktopTextTest {
    private val text = DesktopText()

    @Test
    fun `youtu be links yield a video id`() {
        assertEquals("abc123", youtubeVideoId("https://youtu.be/abc123"))
        assertEquals("abc123", text.videoIdFromLink("https://youtu.be/abc123"))
    }

    @Test
    fun `watch links yield a video id and start time`() {
        assertEquals(
            "vid1",
            youtubeVideoId("https://www.youtube.com/watch?v=vid1&t=90s"),
        )
        assertEquals(90L, youtubeStartSeconds("https://www.youtube.com/watch?v=vid1&t=90s"))
        assertEquals(90L, text.startSecondsOfLink("https://www.youtube.com/watch?v=vid1&t=90s"))
    }

    @Test
    fun `plain text strips tags`() {
        assertEquals("Hello", text.plainText("<b>Hello</b>"))
    }

    @Test
    fun `unknown hosts are not video links`() {
        assertNull(youtubeVideoId("https://example.com/watch?v=nope"))
    }

    @Test
    fun `youtube playlist ids are recognised`() {
        assertEquals(true, isYoutubePlaylistId("PL" + "a".repeat(32)))
        assertEquals(false, isYoutubePlaylistId("private-local-id"))
    }
}
