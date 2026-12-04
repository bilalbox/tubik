package spike

import java.util.concurrent.TimeUnit
import okhttp3.OkHttpClient
import okhttp3.RequestBody.Companion.toRequestBody
import org.schabi.newpipe.extractor.NewPipe
import org.schabi.newpipe.extractor.downloader.Downloader
import org.schabi.newpipe.extractor.downloader.Request
import org.schabi.newpipe.extractor.downloader.Response
import org.schabi.newpipe.extractor.stream.StreamInfo

const val USER_AGENT =
    "Mozilla/5.0 (Windows NT 10.0; Win64; x64; rv:140.0) Gecko/20100101 Firefox/140.0"

val http: OkHttpClient = OkHttpClient.Builder().readTimeout(30, TimeUnit.SECONDS).build()

/** The user agent of the client NewPipe used for the last player request; streams need it. */
@Volatile var playerUserAgent: String = USER_AGENT

private object OkDownloader : Downloader() {
    override fun execute(request: Request): Response {
        if (request.url().contains("/player")) {
            request.headers()["User-Agent"]?.firstOrNull()?.let { playerUserAgent = it }
        }
        val body = request.dataToSend()?.toRequestBody()
        val builder =
            okhttp3.Request.Builder()
                .url(request.url())
                .method(request.httpMethod(), body)
                .header("User-Agent", USER_AGENT)
        request.headers().forEach { (k, vs) ->
            builder.removeHeader(k)
            vs.forEach { builder.addHeader(k, it) }
        }
        http.newCall(builder.build()).execute().use { r ->
            return Response(
                r.code,
                r.message,
                r.headers.toMultimap(),
                r.body.string(),
                r.request.url.toString(),
            )
        }
    }
}

/** One playable pair of adaptive streams, as desktop would get them without a PoToken. */
data class Resolved(
    val title: String,
    val videoUrl: String,
    val videoDesc: String,
    val audioUrl: String,
    val audioDesc: String,
    val durationS: Long,
    val userAgent: String,
)

private var initialised = false

/** [codec] is "avc1", "vp9", "av01" or "" for any; picks the tallest stream up to [maxHeight]. */
fun resolve(id: String, maxHeight: Int = 1080, codec: String = ""): Resolved {
    if (!initialised) {
        NewPipe.init(OkDownloader)
        initialised = true
    }
    val info = StreamInfo.getInfo("https://www.youtube.com/watch?v=$id")
    val video =
        info.videoOnlyStreams
            .filter { it.height <= maxHeight && it.content.startsWith("http") }
            .filter { codec.isEmpty() || it.codec.orEmpty().startsWith(codec) }
            .maxByOrNull { it.height * 1000 + it.fps }
            ?: error("no video stream for $id ($codec ≤${maxHeight}p)")
    val audio =
        info.audioStreams.filter { it.content.startsWith("http") }.maxByOrNull { it.averageBitrate }
            ?: error("no audio stream for $id")
    return Resolved(
        info.name,
        video.content,
        "${video.height}p${video.fps} ${video.codec}",
        audio.content,
        "${audio.averageBitrate}kbps ${audio.codec}",
        info.duration,
        playerUserAgent,
    )
}
