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
    fun `plain text strips tags and decodes entities`() {
        assertEquals("Hello & 'world'", text.plainText("<b>Hello</b> &amp; &#39;world&#39;"))
    }

    @Test
    fun `formatAge uses singular and plural units`() {
        val format = DesktopVideoFormat()
        val now = System.currentTimeMillis()
        assertEquals("1 day ago", format.formatAge(now - 24L * 60 * 60 * 1000))
        assertEquals("2 days ago", format.formatAge(now - 2L * 24 * 60 * 60 * 1000))
        assertEquals("1 hour ago", format.formatAge(now - 60L * 60 * 1000))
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

    @Test
    fun `playlist links yield a playlist id`() {
        assertEquals(
            "PL123456",
            youtubePlaylistId("https://www.youtube.com/playlist?list=PL123456"),
        )
        assertNull(youtubePlaylistId("https://example.com/playlist?list=PL123456"))
    }
}
