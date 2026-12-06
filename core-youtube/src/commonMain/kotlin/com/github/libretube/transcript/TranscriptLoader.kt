package com.github.libretube.transcript

import com.github.libretube.api.obj.Subtitle
import com.github.libretube.player.StreamTransportContext
import java.io.IOException
import java.net.URI
import java.nio.file.Files
import java.nio.file.Path
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import okhttp3.Call
import okhttp3.Callback
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response

/** Fetches raw subtitle text from a remote URL or local file path. */
fun interface SubtitlePayloadSource {
    suspend fun load(source: String): String
}

/** Default [SubtitlePayloadSource] backed by [OkHttpClient] for HTTP(S) and NIO for local files. */
class DefaultSubtitlePayloadSource(
    private val client: OkHttpClient = StreamTransportContext.defaultHttpClient,
    private val io: CoroutineDispatcher = Dispatchers.IO,
) : SubtitlePayloadSource {
    override suspend fun load(source: String): String =
        if (
            source.startsWith("http://", ignoreCase = true) ||
                source.startsWith("https://", ignoreCase = true)
        ) {
            fetchHttp(source)
        } else {
            withContext(io) {
                val path =
                    if (source.startsWith("file://", ignoreCase = true)) {
                        Path.of(URI(source))
                    } else {
                        Path.of(source)
                    }
                Files.readString(path, Charsets.UTF_8)
            }
        }

    private suspend fun fetchHttp(url: String): String = suspendCancellableCoroutine { cont ->
        val request =
            Request.Builder()
                .url(url)
                .header("User-Agent", StreamTransportContext.DEFAULT_USER_AGENT)
                .get()
                .build()
        val call = client.newCall(request)
        cont.invokeOnCancellation { call.cancel() }
        call.enqueue(
            object : Callback {
                override fun onFailure(call: Call, e: IOException) {
                    if (cont.isActive) cont.resumeWithException(e)
                }

                override fun onResponse(call: Call, response: Response) {
                    response.use { resp ->
                        if (!resp.isSuccessful) {
                            if (cont.isActive) {
                                cont.resumeWithException(IOException("HTTP ${resp.code}"))
                            }
                            return
                        }
                        val body =
                            try {
                                resp.body.string()
                            } catch (e: IOException) {
                                if (cont.isActive) cont.resumeWithException(e)
                                return
                            }
                        if (cont.isActive) cont.resume(body)
                    }
                }
            },
        )
    }
}

/** Fetches, parses, deduplicates, and formats a [Subtitle] track into a transcript string. */
class TranscriptLoader(
    private val payloadSource: SubtitlePayloadSource = DefaultSubtitlePayloadSource(),
) {
    suspend fun loadTranscript(subtitle: Subtitle, includeTimestamps: Boolean): String {
        val source =
            subtitle.url?.takeIf { it.isNotBlank() }
                ?: throw IllegalArgumentException("Subtitle source is missing")
        val raw = payloadSource.load(source)
        val cues = SubtitleParser.parse(raw, subtitle.mimeType)
        val formatted = TranscriptFormatter.format(cues, includeTimestamps)
        if (formatted.isBlank()) throw EmptyTranscriptException()
        return formatted
    }
}
