package com.github.libretube.player.parser

import androidx.media3.common.Format
import com.github.libretube.api.obj.PipedStream
import com.github.libretube.player.StreamTransportContext
import com.github.libretube.player.manifest.Representation
import com.github.libretube.util.NewPipeDownloaderImpl
import com.google.protobuf.ByteString
import java.io.ByteArrayOutputStream
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.runBlocking
import misc.Common.FormatId
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.assertNotNull
import org.junit.Test
import video_streaming.FormatInitializationMetadataOuterClass.FormatInitializationMetadata
import video_streaming.MediaHeaderOuterClass.MediaHeader
import video_streaming.UmpPartId.UMPPartId

class SabrClientConcurrencyTest {

    @Test
    fun `concurrent getNextSegment calls for audio and video do not throw ConcurrentModificationException`() {
        val audio = concurrentRep(itag = 140, mime = "audio/mp4", codec = "mp4a.40.2")
        val video = concurrentRep(itag = 137, mime = "video/mp4", codec = "avc1.640028")
        val sabrClient =
            SabrClient(
                videoId = "vid-concurrent",
                url = "https://example.com/sabr",
                ustreamerConfig = ByteString.EMPTY,
                transportContext =
                    StreamTransportContext(
                        videoId = "vid-concurrent",
                        httpClient = concurrentMockClient(),
                    ),
            )
        sabrClient.selectFormat(audio)
        sabrClient.selectFormat(video)

        runBlocking {
            val audioJob =
                async(Dispatchers.Default) {
                    repeat(10) {
                        assertNotNull(
                            sabrClient.getNextSegment(
                                PlaybackRequest.initRequest(audio.formatId(), 0L, 1.0f),
                            ),
                        )
                    }
                }
            val videoJob =
                async(Dispatchers.Default) {
                    repeat(10) {
                        assertNotNull(
                            sabrClient.getNextSegment(
                                PlaybackRequest.initRequest(video.formatId(), 0L, 1.0f),
                            ),
                        )
                    }
                }
            audioJob.await()
            videoJob.await()
        }
    }

    private fun concurrentRep(itag: Int, mime: String, codec: String) =
        Representation(
            Format.Builder().setContainerMimeType(mime).build(),
            PipedStream(
                itag = itag,
                mimeType = mime,
                codec = codec,
                lastModified = 1L,
                durationMs = 60_000L,
            ),
        )

    private fun concurrentMockClient(): OkHttpClient =
        NewPipeDownloaderImpl.httpClient
            .newBuilder()
            .addInterceptor { chain ->
                val body =
                    concat(formatInitBundle(140, 1, "init"), formatInitBundle(137, 2, "vint"))
                Response.Builder()
                    .request(chain.request())
                    .protocol(Protocol.HTTP_1_1)
                    .code(200)
                    .message("OK")
                    .body(body.toResponseBody("application/vnd.yt-ump".toMediaType()))
                    .build()
            }
            .build()

    private fun formatInitBundle(itag: Int, headerId: Int, text: String): ByteArray =
        concat(
            umpPart(
                UMPPartId.FORMAT_INITIALIZATION_METADATA,
                formatInitMeta("vid-concurrent", itag = itag),
            ),
            umpPart(
                UMPPartId.MEDIA_HEADER,
                mediaHeader("vid-concurrent", headerId = headerId, itag = itag),
            ),
            umpPart(UMPPartId.MEDIA, concat(byteArrayOf(headerId.toByte()), text.toByteArray())),
            umpPart(UMPPartId.MEDIA_END, byteArrayOf(headerId.toByte())),
        )

    private fun formatInitMeta(videoId: String, itag: Int): ByteArray =
        FormatInitializationMetadata.newBuilder()
            .setVideoId(videoId)
            .setFormatId(FormatId.newBuilder().setItag(itag).setLastModified(1L).build())
            .setEndTimeMs(60_000L)
            .setEndSegmentNumber(10L)
            .build()
            .toByteArray()

    private fun mediaHeader(videoId: String, headerId: Int, itag: Int): ByteArray =
        MediaHeader.newBuilder()
            .setVideoId(videoId)
            .setHeaderId(headerId)
            .setItag(itag)
            .setFormatId(FormatId.newBuilder().setItag(itag).setLastModified(1L).build())
            .setSequenceNumber(0L)
            .setIsInitSeg(true)
            .setDurationMs(5_000L)
            .setContentLength(4L)
            .build()
            .toByteArray()

    private fun umpPart(type: UMPPartId, payload: ByteArray): ByteArray =
        concat(byteArrayOf(type.number.toByte()), byteArrayOf(payload.size.toByte()), payload)

    private fun concat(vararg parts: ByteArray): ByteArray {
        val out = ByteArrayOutputStream()
        for (p in parts) out.write(p)
        return out.toByteArray()
    }
}
