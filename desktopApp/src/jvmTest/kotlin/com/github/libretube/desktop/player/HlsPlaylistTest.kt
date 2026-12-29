package com.github.libretube.desktop.player

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** The lines are as YouTube wrote them on 2026-12-29, with shorter links. */
class HlsPlaylistTest {
    private val dubbedArabic = "Cg8KBWFjb250EgZkdWJiZWQKCgoEbGFuZxICYXI"
    private val originalEnglish = "ChEKBWFjb250EghvcmlnaW5hbAoNCgRsYW5nEgVlbi1VUw"

    private val dubbed =
        listOf(
            "#EXTM3U",
            audio("233", "ar-low", "ar.3", dubbedArabic),
            audio("233", "en-low", "en-US.4", originalEnglish),
            audio("234", "ar", "ar.3", dubbedArabic),
            audio("234", "en", "en-US.4", originalEnglish),
            """#EXT-X-MEDIA:URI="vtt",TYPE=SUBTITLES,GROUP-ID="vtt",LANGUAGE="en",NAME="English"""",
            video("vp09.00.10.08,mp4a.40.5", "256x144", 104_349, "233"),
            "144",
            video("avc1.4D401F,mp4a.40.2", "1280x720", 2_316_916, "234"),
            "720-h264",
            video("vp09.00.31.08,mp4a.40.2", "1280x720", 9_991_520, "234"),
            "720-vp9",
            video("vp09.00.40.08,mp4a.40.2", "1920x1080", 4_754_804, "234"),
            "1080",
            video("vp09.02.51.10,mp4a.40.2", "1920x1080", 9_754_804, "234", range = "PQ"),
            "1080-hdr",
        )

    @Test
    fun `picks the tallest picture up to the limit, in H264 if there is a choice`() {
        assertEquals(720, choose(dubbed, 720)?.height)
        assertEquals("$BASE/720-h264", choose(dubbed, 720)?.videoUrl)
        assertEquals("$BASE/1080", choose(dubbed, 4_320)?.videoUrl)
        assertEquals("$BASE/144", choose(dubbed, 100)?.videoUrl)
    }

    @Test
    fun `picks the chosen language, or else the original one`() {
        assertEquals("$BASE/en", choose(dubbed, 720, "en-US.4")?.audioUrl)
        assertEquals("$BASE/ar", choose(dubbed, 720, "ar.3")?.audioUrl)
        assertEquals("$BASE/en", choose(dubbed, 720, "fr.3")?.audioUrl)
        assertEquals("$BASE/en", choose(dubbed, 720, null)?.audioUrl)
        assertEquals("$BASE/en-low", choose(dubbed, 720, "en-US.4", lowest = true)?.audioUrl)
    }

    @Test
    fun `a video in one language names no track`() {
        val lines =
            listOf(
                """#EXT-X-MEDIA:URI="https://other.test/a",TYPE=AUDIO,GROUP-ID="234",NAME="Default"""",
                video("avc1.4D401F,mp4a.40.2", "1280x720", 1, "234"),
                "720",
            )
        assertEquals("https://other.test/a", choose(lines, 720, "en.4")?.audioUrl)
    }

    @Test
    fun `sound that comes with the picture has no link of its own`() {
        val lines = listOf(video("avc1.4D401F,mp4a.40.2", "1280x720", 1, null), "720")
        assertEquals(choose(lines, 720)?.videoUrl, choose(lines, 720)?.audioUrl)
    }

    @Test
    fun `a list of parts has no qualities to choose from`() {
        assertNull(choose(listOf("#EXTM3U", "#EXTINF:5.0,", "part0.ts"), 720))
    }

    private fun choose(
        lines: List<String>,
        maxHeight: Int,
        track: String? = null,
        lowest: Boolean = false,
    ) = HlsPlaylist.parse(lines.joinToString("\n"), "$BASE/list").choose(maxHeight, track, lowest)

    private fun audio(group: String, link: String, id: String, kind: String) =
        """#EXT-X-MEDIA:URI="$link",TYPE=AUDIO,GROUP-ID="$group",LANGUAGE="x",NAME="A, b - c",""" +
            """YT-EXT-XTAGS="$kind",YT-EXT-AUDIO-CONTENT-ID="$id",DEFAULT=NO,AUTOSELECT=YES"""

    private fun video(
        codecs: String,
        size: String,
        bandwidth: Int,
        group: String?,
        range: String = "SDR",
    ) =
        """#EXT-X-STREAM-INF:BANDWIDTH=$bandwidth,CODECS="$codecs",RESOLUTION=$size,""" +
            "FRAME-RATE=24,VIDEO-RANGE=$range" +
            group?.let { ",AUDIO=\"$it\"" }.orEmpty() +
            ",CLOSED-CAPTIONS=NONE"

    private companion object {
        const val BASE = "https://list.test"
    }
}
