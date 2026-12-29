package com.github.libretube.desktop

import com.github.libretube.api.NewPipeMediaServiceRepository
import com.github.libretube.api.obj.PipedStream
import com.github.libretube.desktop.player.HlsPlaylist
import com.github.libretube.helpers.NewPipeExtractorInstance
import com.github.libretube.youtube.YouTubeRuntime
import java.net.URI
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.runBlocking
import okhttp3.Request
import okhttp3.Response
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test

/**
 * YouTube canary from spike 032 (plan 036). Skipped unless `TUBIK_YOUTUBE_CANARY=1`. Stays out of
 * `gate.sh`; `tools/release/youtube_canary.py` runs it weekly and reads its `CANARY` lines.
 *
 * It asks for the middle of each file, as YouTube limits some links to the first minute. Those are
 * fine as long as HLS plays instead (plan 050).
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
                val aCode = middleCode(bestA, ua)
                val vCode = middleCode(bestV, ua)
                val isLimited = aCode == 403 || vCode == 403
                val hls = if (isLimited) hlsCodes(streams.hls, ua) else emptyList()
                val plays = if (isLimited) hls.all { it == 200 } else aCode == 206 && vCode == 206
                require(plays) { "audio range HTTP $aCode, video range HTTP $vCode, HLS $hls" }
                "ok a=${audio.size} v=${video.size} bestV=${bestV.height}p limited=$isLimited"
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

    private fun middleCode(stream: PipedStream, ua: String): Int {
        val start = stream.contentLength.coerceAtLeast(0L) / 2
        return get(stream.url.orEmpty(), ua, "bytes=$start-${start + 65_535}") { it.code }
    }

    /** What the middle parts of the picture and the sound answer. */
    private fun hlsCodes(url: String?, ua: String): List<Int> {
        val list = requireNotNull(url) { "range HTTP 403 and no HLS" }
        val choice = HlsPlaylist.parse(text(list, ua), list).choose(1080, null, false)
        requireNotNull(choice) { "range HTTP 403 and no qualities in HLS" }
        return listOf(choice.videoUrl, choice.audioUrl).map { playlist ->
            val parts = text(playlist, ua).lines().filter { it.isNotBlank() && !it.startsWith("#") }
            val part = URI(playlist).resolve(parts[parts.size / 2]).toString()
            get(part, ua) { it.code }
        }
    }

    private fun text(url: String, ua: String): String = get(url, ua) { it.body.string() }

    private fun <T> get(url: String, ua: String, range: String? = null, read: (Response) -> T): T {
        val request = Request.Builder().url(url).header("User-Agent", ua)
        range?.let { request.header("Range", it) }
        return NewPipeExtractorInstance.httpClient.newCall(request.build()).execute().use(read)
    }
}
