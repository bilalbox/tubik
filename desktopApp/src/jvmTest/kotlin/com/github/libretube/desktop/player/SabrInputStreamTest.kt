package com.github.libretube.desktop.player

import com.github.libretube.api.obj.PipedStream
import com.github.libretube.player.StreamTransportContext
import com.github.libretube.player.manifest.SabrRepresentation
import com.github.libretube.player.parser.SabrClient
import com.github.libretube.util.NewPipeDownloaderImpl
import com.google.protobuf.ByteString
import java.io.ByteArrayOutputStream
import java.io.IOException
import misc.Common.FormatId
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import okio.Buffer
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertThrows
import org.junit.Test
import video_streaming.FormatInitializationMetadataOuterClass.FormatInitializationMetadata
import video_streaming.MediaHeaderOuterClass.MediaHeader
import video_streaming.UmpPartId.UMPPartId
import video_streaming.VideoPlaybackAbrRequestOuterClass.VideoPlaybackAbrRequest

@Suppress("LongMethod")
class SabrInputStreamTest {
    @Test
    fun `SabrInputStream reads init and media segments sequentially until endSegmentNumber`() {
        val rep =
            SabrRepresentation(
                PipedStream(
                    itag = 251,
                    mimeType = "audio/mp4",
                    codec = "mp4a.40.2",
                    lastModified = 1L,
                    durationMs = 10_000L,
                ),
            )
        var callCount = 0
        val client =
            NewPipeDownloaderImpl.httpClient
                .newBuilder()
                .addInterceptor { chain ->
                    val req = chain.request()
                    val sink = Buffer()
                    req.body!!.writeTo(sink)
                    VideoPlaybackAbrRequest.parseFrom(sink.readByteArray())

                    val body =
                        when (callCount++) {
                            0 ->
                                concat(
                                    umpPart(
                                        UMPPartId.FORMAT_INITIALIZATION_METADATA,
                                        formatInitMeta("vid-sabr-stream", itag = 251, endSeg = 1L),
                                    ),
                                    umpPart(
                                        UMPPartId.MEDIA_HEADER,
                                        mediaHeader(
                                            "vid-sabr-stream",
                                            headerId = 1,
                                            seq = 0L,
                                            isInit = true,
                                            length = 4,
                                        ),
                                    ),
                                    umpPart(
                                        UMPPartId.MEDIA,
                                        concat(encodeVarint(1), "INIT".toByteArray()),
                                    ),
                                    umpPart(UMPPartId.MEDIA_END, encodeVarint(1)),
                                )
                            else ->
                                concat(
                                    umpPart(
                                        UMPPartId.MEDIA_HEADER,
                                        mediaHeader(
                                            "vid-sabr-stream",
                                            headerId = 2,
                                            seq = 1L,
                                            isInit = false,
                                            length = 4,
                                        ),
                                    ),
                                    umpPart(
                                        UMPPartId.MEDIA,
                                        concat(encodeVarint(2), "DATA".toByteArray()),
                                    ),
                                    umpPart(UMPPartId.MEDIA_END, encodeVarint(2)),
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
                videoId = "vid-sabr-stream",
                url = "https://rr1---sn-test.googlevideo.com/videoplayback",
                ustreamerConfig = ByteString.EMPTY,
                transportContext =
                    StreamTransportContext(videoId = "vid-sabr-stream", httpClient = client),
            )

        SabrInputStream(sabrClient, rep).use { stream ->
            val all = stream.readBytes()
            assertArrayEquals("INITDATA".toByteArray(), all)
            assertEquals(-1, stream.read())
        }
    }

    @Test
    fun `SabrInputStream records failure on HTTP error`() {
        val rep =
            SabrRepresentation(
                PipedStream(
                    itag = 251,
                    mimeType = "audio/mp4",
                    codec = "mp4a.40.2",
                    lastModified = 1L,
                    durationMs = 10_000L,
                ),
            )
        val client =
            NewPipeDownloaderImpl.httpClient
                .newBuilder()
                .addInterceptor { chain ->
                    Response.Builder()
                        .request(chain.request())
                        .protocol(Protocol.HTTP_2)
                        .code(403)
                        .message("Forbidden")
                        .body("".toResponseBody("application/vnd.yt-ump".toMediaType()))
                        .build()
                }
                .build()

        val sabrClient =
            SabrClient(
                videoId = "vid-sabr-err",
                url = "https://rr1---sn-test.googlevideo.com/videoplayback",
                ustreamerConfig = ByteString.EMPTY,
                transportContext =
                    StreamTransportContext(videoId = "vid-sabr-err", httpClient = client),
            )

        SabrInputStream(sabrClient, rep).use { stream ->
            assertThrows(IOException::class.java) { stream.read() }
            assertNotNull(stream.failure)
        }
    }

    private fun formatInitMeta(videoId: String, itag: Int, endSeg: Long): ByteArray =
        FormatInitializationMetadata.newBuilder()
            .setVideoId(videoId)
            .setFormatId(FormatId.newBuilder().setItag(itag).setLastModified(1L).build())
            .setEndTimeMs(10_000L)
            .setEndSegmentNumber(endSeg)
            .build()
            .toByteArray()

    private fun mediaHeader(
        videoId: String,
        headerId: Int,
        seq: Long,
        isInit: Boolean,
        length: Long,
    ): ByteArray =
        MediaHeader.newBuilder()
            .setVideoId(videoId)
            .setHeaderId(headerId)
            .setItag(251)
            .setFormatId(FormatId.newBuilder().setItag(251).setLastModified(1L).build())
            .setSequenceNumber(seq)
            .setIsInitSeg(isInit)
            .setDurationMs(5_000L)
            .setContentLength(length)
            .build()
            .toByteArray()

    private fun umpPart(type: UMPPartId, payload: ByteArray): ByteArray =
        concat(encodeVarint(type.number), encodeVarint(payload.size), payload)

    private fun encodeVarint(value: Int): ByteArray {
        require(value in 0..127)
        return byteArrayOf(value.toByte())
    }

    private fun concat(vararg parts: ByteArray): ByteArray {
        val out = ByteArrayOutputStream()
        for (p in parts) out.write(p)
        return out.toByteArray()
    }
}
