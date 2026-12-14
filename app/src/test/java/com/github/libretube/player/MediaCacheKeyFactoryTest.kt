package com.github.libretube.player

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Test

class MediaCacheKeyFactoryTest {
    @Test
    fun `differently signed googlevideo URLs for same videoId and itag share cache key`() {
        val urlA =
            "https://rr1---sn-a.googlevideo.com/videoplayback?id=abc&itag=251&lmt=1700000&sig=SIG_1&expire=100"
        val urlB =
            "https://rr4---sn-b.googlevideo.com/videoplayback?id=abc&itag=251&lmt=1700000&sig=SIG_2&expire=999"

        val keyA = MediaCacheKeyFactory.normalizeKey(urlA, "vid_123")
        val keyB = MediaCacheKeyFactory.normalizeKey(urlB, "vid_123")

        assertEquals("yt:vid_123:251:1700000", keyA)
        assertEquals(keyA, keyB)
    }

    @Test
    fun `different itag or lmt produces distinct cache keys`() {
        val url251 = "https://rr1---sn-a.googlevideo.com/videoplayback?itag=251&lmt=100"
        val url140 = "https://rr1---sn-a.googlevideo.com/videoplayback?itag=140&lmt=100"
        val url251NewLmt = "https://rr1---sn-a.googlevideo.com/videoplayback?itag=251&lmt=200"

        assertNotEquals(
            MediaCacheKeyFactory.normalizeKey(url251, "vid_1"),
            MediaCacheKeyFactory.normalizeKey(url140, "vid_1"),
        )
        assertNotEquals(
            MediaCacheKeyFactory.normalizeKey(url251, "vid_1"),
            MediaCacheKeyFactory.normalizeKey(url251NewLmt, "vid_1"),
        )
    }

    @Test
    fun `non-googlevideo URLs keep original URI as cache key`() {
        val hlsUrl = "https://manifest.googlevideo.com/api/manifest/hls_variant/id/vid_1.m3u8"
        val subUrl = "https://www.youtube.com/api/timedtext?v=vid_1&lang=en"

        assertEquals(hlsUrl, MediaCacheKeyFactory.normalizeKey(hlsUrl, "vid_1"))
        assertEquals(subUrl, MediaCacheKeyFactory.normalizeKey(subUrl, "vid_1"))
    }
}
