package com.github.libretube.spike

import com.github.libretube.api.NewPipeMediaServiceRepository
import com.github.libretube.api.obj.PipedStream
import com.github.libretube.helpers.NewPipeExtractorInstance
import com.github.libretube.youtube.YouTubeRuntime
import kotlinx.coroutines.runBlocking
import okhttp3.Request
import org.junit.Assume.assumeTrue
import org.junit.Test

/** Spike 032 (throwaway): what plays on desktop when no PoToken can be minted. */
class DesktopStreamProbe {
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
    fun probe() {
        assumeTrue(System.getenv("TUBIK_SPIKE") == "1")
        YouTubeRuntime.supportsWebViewProvider = { false }
        NewPipeExtractorInstance.init()
        val repo = NewPipeMediaServiceRepository()
        for (id in ids) {
            val line = runCatching {
                val s = runBlocking { repo.getStreams(id) }
                val ua = repo.getStreamTransportContext(id).userAgent ?: "Mozilla/5.0"
                val audio = s.audioStreams
                val video = s.videoStreams
                val sabr = (audio + video).count { it.url?.startsWith("sabr://") == true }
                val bestA = audio.filter(::http).maxByOrNull { it.bitrate ?: 0 }
                val bestV = video.filter(::http).maxByOrNull { it.height ?: 0 }
                "a=${audio.size} v=${video.size} sabr=$sabr dash=${s.dash != null} " +
                    "hls=${s.hls != null} bestV=${bestV?.height}p ${bestV?.codec} " +
                    "A:${range(bestA?.url, ua)} V:${range(bestV?.url, ua)} " +
                    "Vmid:${range(bestV?.url, ua, bestV?.contentLength)} " +
                    "Vrate:${rate(bestV?.url, ua)}"
            }
                .getOrElse { "ERROR ${it::class.simpleName}: ${it.message?.take(140)}" }
            println("PROBE $id $line")
        }
    }

    private fun http(s: PipedStream) = s.url?.startsWith("http") == true

    private fun rate(url: String?, ua: String): String {
        url ?: return "none"
        val start = System.nanoTime()
        var total = 0L
        var chunk = 0L
        while (total < 8_000_000) {
            val end = chunk + 1_000_000 - 1
            val req =
                Request.Builder()
                    .url(url)
                    .header("Range", "bytes=$chunk-$end")
                    .header("User-Agent", ua)
                    .build()
            val code =
                NewPipeExtractorInstance.httpClient.newCall(req).execute().use {
                    if (it.code == 206) total += it.body.bytes().size
                    it.code
                }
            if (code != 206) return "stopped@${total / 1_000_000}MB code=$code"
            chunk = end + 1
        }
        val secs = (System.nanoTime() - start) / 1e9
        return "%.1fMB/s".format(total / 1e6 / secs)
    }

    private fun range(url: String?, ua: String, length: Long? = null): String {
        url ?: return "none"
        val from = (length ?: 0L) / 2
        val req =
            Request.Builder()
                .url(url)
                .header("Range", "bytes=$from-${from + 65535}")
                .header("User-Agent", ua)
                .build()
        return runCatching {
            NewPipeExtractorInstance.httpClient.newCall(req).execute().use {
                "${it.code}/${it.body.bytes().size}B"
            }
        }
            .getOrElse { "fail:${it::class.simpleName}" }
    }
}
