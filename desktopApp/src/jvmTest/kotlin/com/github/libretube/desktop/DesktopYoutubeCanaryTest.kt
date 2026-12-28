package com.github.libretube.desktop

import com.github.libretube.api.NewPipeMediaServiceRepository
import com.github.libretube.api.obj.PipedStream
import com.github.libretube.helpers.NewPipeExtractorInstance
import com.github.libretube.youtube.YouTubeRuntime
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.runBlocking
import okhttp3.Request
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test

/**
 * YouTube canary from spike 032 (plan 036). Skipped unless `TUBIK_YOUTUBE_CANARY=1`. Stays out of
 * `gate.sh`; `tools/release/youtube_canary.py` runs it weekly and reads its `CANARY` lines.
 */
class DesktopYoutubeCanaryTest {
    private val ids =
        listOf(
            "dQw4w9WgXcQ",
            "jNQXAC9IVRw",
            "9bZkp7q19f0",
            "kJQP7kiw5Fk",
            "aqz-KE-bpKQ",
            "M7lc1UVf-VE",
            "rfscVS0vtbw",
            "8jPQjjsBbIc",
            "XqZsoesa55w",
            "Ks-_Mh1QhMc",
        )

    @Test
    fun `token-free adaptive streams still play on desktop`() {
        assumeTrue(
            "set TUBIK_YOUTUBE_CANARY=1 to run the weekly YouTube canary",
            System.getenv("TUBIK_YOUTUBE_CANARY") == "1",
        )
        YouTubeRuntime.supportsWebViewProvider = { false }
        NewPipeExtractorInstance.init()
        val repo = NewPipeMediaServiceRepository()
        val failures = AtomicInteger(0)
        val lines = mutableListOf<String>()
        for (id in ids) {
            val line = runCatching {
                val streams = runBlocking { repo.getStreams(id) }
                val ua = repo.getStreamTransportContext(id).userAgent ?: "Mozilla/5.0"
                val audio = streams.audioStreams.filter(::http)
                val video = streams.videoStreams.filter(::http)
                require(audio.isNotEmpty()) { "no http audio" }
                require(video.isNotEmpty()) { "no http video" }
                val bestA = audio.maxBy { it.bitrate ?: 0 }
                val bestV = video.maxBy { it.height ?: 0 }
                val aCode = rangeCode(bestA.url, ua)
                val vCode = rangeCode(bestV.url, ua)
                require(aCode == 206) { "audio range HTTP $aCode" }
                require(vCode == 206) { "video range HTTP $vCode" }
                "ok a=${audio.size} v=${video.size} bestV=${bestV.height}p"
            }
                .getOrElse {
                    failures.incrementAndGet()
                    "ERROR ${it::class.simpleName}: ${it.message?.take(140)}"
                }
            val entry = "CANARY $id $line"
            lines.add(entry)
            println(entry)
        }
        assertTrue(
            "YouTube canary failures=${failures.get()} (token-free adaptive path broken)\n" +
                lines.joinToString("\n"),
            failures.get() == 0,
        )
    }

    private fun http(s: PipedStream) = s.url?.startsWith("http") == true

    private fun rangeCode(url: String?, ua: String): Int {
        url ?: return -1
        val req =
            Request.Builder()
                .url(url)
                .header("Range", "bytes=0-65535")
                .header("User-Agent", ua)
                .build()
        return NewPipeExtractorInstance.httpClient.newCall(req).execute().use { it.code }
    }
}
