package com.github.libretube.util

import android.net.Uri
import androidx.media3.common.C
import androidx.media3.exoplayer.hls.playlist.HlsMultivariantPlaylist
import java.io.ByteArrayInputStream
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(application = android.app.Application::class)
class YoutubeHlsPlaylistParserTest {
    @Test
    fun `parses multivariant HLS playlist and keeps audio renditions`() {
        val manifest =
            """
            #EXTM3U
            #EXT-X-MEDIA:TYPE=AUDIO,GROUP-ID="aud",NAME="English",LANGUAGE="en",DEFAULT=YES,URI="https://example.com/audio/acont=dubbed"
            #EXT-X-STREAM-INF:BANDWIDTH=1200000,RESOLUTION=1280x720,AUDIO="aud"
            https://example.com/video.m3u8
            """
                .trimIndent()

        val parsed =
            YoutubeHlsPlaylistParser.Factory()
                .createPlaylistParser()
                .parse(
                    Uri.parse("https://example.com/master.m3u8"),
                    ByteArrayInputStream(manifest.toByteArray()),
                )

        assertTrue(parsed is HlsMultivariantPlaylist)
        val multi = parsed as HlsMultivariantPlaylist
        assertEquals(1, multi.variants.size)
        assertEquals(1, multi.audios.size)
        // no sgoap xtags in the URL, so no extra role flags are added
        assertEquals(0, multi.audios.first().format.roleFlags and C.ROLE_FLAG_DUB)
    }
}
