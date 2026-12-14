package com.github.libretube.player.parser

import com.github.libretube.api.obj.PipedStream
import com.github.libretube.player.StreamTransportContext
import com.github.libretube.player.manifest.SabrRepresentation
import com.github.libretube.util.NewPipeDownloaderImpl
import com.google.protobuf.ByteString
import java.io.ByteArrayOutputStream
import misc.Common.FormatId
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import video_streaming.FormatInitializationMetadataOuterClass.FormatInitializationMetadata
import video_streaming.MediaHeaderOuterClass.MediaHeader
import video_streaming.SabrRedirectOuterClass.SabrRedirect
import video_streaming.UmpPartId.UMPPartId

@Suppress("LongMethod")
class SabrClientRedirectTest {
    @Test
    fun `getNextSegment follows SABR_REDIRECT when initial response contains no media`() {
        val rep =
            SabrRepresentation(
                PipedStream(
                    itag = 251,
                    mimeType = "audio/mp4",
                    codec = "mp4a.40.2",
                    lastModified = 1L,
                    durationMs = 60_000L,
                ),
            )
        val requestedUrls = mutableListOf<String>()

        val client =
            NewPipeDownloaderImpl.httpClient
                .newBuilder()
                .addInterceptor { chain ->
                    val req = chain.request()
                    val url = req.url.toString()
                    requestedUrls.add(url)
                    val body =
                        if (url.contains("host=first")) {
                            umpPart(
                                UMPPartId.SABR_REDIRECT,
                                SabrRedirect.newBuilder()
                                    .setUrl(
                                        "https://rr2---sn-test.googlevideo.com/videoplayback?host=second",
                                    )
                                    .build()
                                    .toByteArray(),
                            )
                        } else {
                            concat(
                                umpPart(
                                    UMPPartId.FORMAT_INITIALIZATION_METADATA,
                                    formatInitMeta("vid-redir", itag = 251),
                                ),
                                umpPart(
                                    UMPPartId.MEDIA_HEADER,
                                    mediaHeader("vid-redir", itag = 251, length = 4),
                                ),
                                umpPart(
                                    UMPPartId.MEDIA,
                                    concat(encodeVarint(1), "ok!!".toByteArray()),
                                ),
                                umpPart(UMPPartId.MEDIA_END, encodeVarint(1)),
                            )
                        }
                    Response.Builder()
                        .request(req)
                        .protocol(Protocol.HTTP_2)
                        .code(200)
                        .message("OK")
                        .body(body.toResponseBody("application/vnd.yt-ump".toMediaType()))
                        .build()
                }
                .build()

        val sabrClient =
            SabrClient(
                videoId = "vid-redir",
                url = "https://rr1---sn-test.googlevideo.com/videoplayback?host=first",
                ustreamerConfig = ByteString.EMPTY,
                transportContext =
                    StreamTransportContext(videoId = "vid-redir", httpClient = client),
            )
        sabrClient.selectFormat(rep)

        val seg = sabrClient.getNextSegment(PlaybackRequest.initRequest(rep.formatId(), 0L, 1.0f))
        assertNotNull(seg)
        val buf = CompositeBuffer.fromSlices(seg!!.data)
        val out = ByteArray(buf.remaining())
        buf.read(out, 0, out.size)
        assertArrayEquals("ok!!".toByteArray(), out)
        assertEquals(2, requestedUrls.size)
        assertTrue(requestedUrls[0].contains("host=first") && requestedUrls[0].contains("rn=1"))
        assertTrue(requestedUrls[1].contains("host=second") && requestedUrls[1].contains("rn=2"))
    }

    private fun formatInitMeta(videoId: String, itag: Int): ByteArray =
        FormatInitializationMetadata.newBuilder()
            .setVideoId(videoId)
            .setFormatId(FormatId.newBuilder().setItag(itag).setLastModified(1L).build())
            .setEndTimeMs(60_000L)
            .setEndSegmentNumber(10L)
            .build()
            .toByteArray()

    private fun mediaHeader(videoId: String, itag: Int, length: Long): ByteArray =
        MediaHeader.newBuilder()
            .setVideoId(videoId)
            .setHeaderId(1)
            .setItag(itag)
            .setFormatId(FormatId.newBuilder().setItag(itag).setLastModified(1L).build())
            .setSequenceNumber(0L)
            .setIsInitSeg(true)
            .setDurationMs(5_000L)
            .setContentLength(length)
            .build()
            .toByteArray()

    private fun umpPart(type: UMPPartId, payload: ByteArray): ByteArray =
        concat(encodeVarint(type.number), encodeVarint(payload.size), payload)

    private fun encodeVarint(value: Int): ByteArray {
        require(value in 0..127) { "Test helper supports 1-byte varints (0..127), got $value" }
        return byteArrayOf(value.toByte())
    }

    private fun concat(vararg parts: ByteArray): ByteArray {
        val out = ByteArrayOutputStream()
        for (p in parts) out.write(p)
        return out.toByteArray()
    }
}
