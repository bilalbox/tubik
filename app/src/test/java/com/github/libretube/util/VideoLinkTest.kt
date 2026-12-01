package com.github.libretube.util

import androidx.core.net.toUri
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

private const val Current = "current-_01"
private const val Other = "other-_0123"
private const val ChannelId = "UC0123456789abcdefghij-_"

@RunWith(RobolectricTestRunner::class)
class VideoLinkTest {
    private fun of(url: String, allowlist: Boolean = false, current: String? = Current) =
        VideoLink.of(url.toUri(), current, allowlist)

    private fun onBoth(url: String, expected: VideoLink) {
        assertEquals(url, expected, of(url))
        assertEquals("$url with the Allowlist", expected, of(url, allowlist = true))
    }

    @Test
    fun `a time of the current video is sought`() {
        onBoth("https://www.youtube.com/watch?v=$Current&t=83", VideoLink.Seek(83))
        onBoth("https://youtu.be/$Current?t=83", VideoLink.Seek(83))
        onBoth("https://youtu.be/$Current?t=0", VideoLink.Seek(0))
        onBoth("https://youtu.be/$Current", VideoLink.Nowhere)
    }

    @Test
    fun `other videos are played here`() {
        onBoth("https://www.youtube.com/watch?v=$Other", VideoLink.Play(Other))
        onBoth("https://m.youtube.com/watch?v=$Other&t=5", VideoLink.Play(Other, 5))
        onBoth("https://youtu.be/$Other?t=5", VideoLink.Play(Other, 5))
        onBoth("https://piped.video/watch?v=$Other", VideoLink.Play(Other))
        assertEquals(
            VideoLink.Play(Current),
            of("https://youtu.be/$Current", allowlist = true, current = null),
        )
    }

    @Test
    fun `without the Allowlist other links are opened outside`() {
        listOf("https://a.example/watch?v=$Other", "https://www.youtube.com/shorts/$Other")
            .forEach {
                assertEquals(it, VideoLink.Outside(it.toUri()), of(it))
            }
    }

    @Test
    fun `with the Allowlist every kind of YouTube link stays here`() {
        listOf(
                "https://youtube.com/watch?v=$Other",
                "http://YOUTUBE.com/watch?v=$Other",
                "https://music.youtube.com/watch?v=$Other",
                "https://www.youtube.com/shorts/$Other",
                "https://www.youtube.com/live/$Other",
                "https://www.youtube.com/embed/$Other",
                "https://www.youtube-nocookie.com/embed/$Other",
            )
            .forEach { assertEquals(it, VideoLink.Play(Other), of(it, allowlist = true)) }
        assertEquals(
            VideoLink.Channel(ChannelId),
            of("https://www.youtube.com/channel/$ChannelId/videos", allowlist = true),
        )
        assertEquals(
            VideoLink.Playlist("PL-_1"),
            of("https://www.youtube.com/playlist?list=PL-_1", allowlist = true),
        )
    }

    @Test
    fun `handles stay here`() {
        listOf("@handle", "@handle/videos", "@a.b_c-1").forEach {
            onBoth(
                "https://www.youtube.com/$it",
                VideoLink.NamedChannel(it.substringBefore('/')),
            )
        }
        onBoth(
            "https://www.youtube.com/@%D7%90%D7%91%D7%92",
            VideoLink.NamedChannel("@\u05d0\u05d1\u05d2"),
        )
    }

    @Test
    fun `without the Allowlist handles of other sites are opened outside`() {
        listOf(
                "https://mastodon.example/@handle",
                "https://www.youtube.com.a.example/@handle",
                "ftp://www.youtube.com/@handle",
            )
            .forEach { assertEquals(it, VideoLink.Outside(it.toUri()), of(it)) }
    }

    @Test
    fun `with the Allowlist nothing else is opened`() {
        listOf(
                "https://a.example",
                "https://a.example/watch?v=$Other",
                "https://youtube.com.a.example/watch?v=$Other",
                "https://a.example@evil.example/watch?v=$Other",
                "https://www.youtube.com",
                "https://www.youtube.com/@",
                "https://www.youtube.com/@a%2F..%2Fredirect",
                "https://www.youtube.com/@a%3Fq=b",
                "https://a.example/@handle",
                "https://youtu.be/@handle",
                "https://www.youtube.com/hashtag/$Other",
                "https://www.youtube.com/redirect?q=https://a.example",
                "https://www.youtube.com/watch_videos?video_ids=$Other",
                "https://www.youtube.com/watch?v=",
                "https://www.youtube.com/watch?v=../../redirect",
                "https://www.youtube.com/shorts/$Other/more",
                "https://www.youtube.com/shorts/more/$Other",
                "https://www.youtube.com/channel/",
                "https://www.youtube.com/channel/other",
                "https://www.youtube.com/playlist",
                "https://www.youtube.com/playlist?list=a/b",
                "https://youtu.be/a/$Other",
                "ftp://www.youtube.com/watch?v=$Other",
                "intent://www.youtube.com/watch?v=$Other#Intent;end",
                "mailto:a@a.example",
                "",
            )
            .forEach { assertEquals(it, VideoLink.Blocked, of(it, allowlist = true)) }
    }
}
