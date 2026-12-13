package com.github.libretube.downloads

import com.github.libretube.api.obj.PipedStream
import com.github.libretube.db.obj.DownloadItem
import com.github.libretube.enums.FileType
import com.github.libretube.player.StreamTransportContext
import com.github.libretube.player.manifest.SabrRepresentation
import com.github.libretube.player.parser.SabrClient
import com.github.libretube.util.NewPipeDownloaderImpl
import com.google.protobuf.ByteString
import java.io.ByteArrayOutputStream
import java.nio.file.Files
import java.nio.file.StandardOpenOption
import kotlinx.coroutines.runBlocking
import misc.Common.FormatId
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import okio.Buffer
import okio.buffer
import okio.sink
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import video_streaming.FormatInitializationMetadataOuterClass.FormatInitializationMetadata
import video_streaming.MediaHeaderOuterClass.MediaHeader
import video_streaming.UmpPartId.UMPPartId
import video_streaming.VideoPlaybackAbrRequestOuterClass.VideoPlaybackAbrRequest

class SabrDownloadProviderTest {

    private fun testRep(itag: Int = 140) =
        SabrRepresentation(
            PipedStream(
                itag = itag,
                mimeType = "audio/mp4",
                codec = "mp4a.40.2",
                lastModified = 1L,
                durationMs = 15_000L,
            ),
        )

    private fun testItem() =
        DownloadItem(
            id = 1,
            type = FileType.AUDIO,
            videoId = "vid-sabr",
            fileName = "vid-sabr.m4a",
            path = "/tmp/vid-sabr.m4a",
        )

    private fun mockClient(endSegmentNumber: Long = 3L): OkHttpClient =
        NewPipeDownloaderImpl.httpClient
            .newBuilder()
            .addInterceptor { chain ->
                val abrReq =
                    VideoPlaybackAbrRequest.parseFrom(
                        Buffer().apply { chain.request().body!!.writeTo(this) }.readByteArray(),
                    )
                val segSeq = (abrReq.clientAbrState.playerTimeMs / 5_000L) + 1L
                val body =
                    concat(
                        formatInitPart(endSegmentNumber),
                        mediaSegmentPart(headerId = 1, seq = 0L, isInit = true, text = "INIT|"),
                        mediaSegmentPart(
                            headerId = 2,
                            seq = segSeq,
                            isInit = false,
                            text = "SEG$segSeq|",
                        ),
                    )
                Response.Builder()
                    .request(chain.request())
                    .protocol(Protocol.HTTP_1_1)
                    .code(200)
                    .message("OK")
                    .body(body.toResponseBody("application/vnd.yt-ump".toMediaType()))
                    .build()
            }
            .build()

    private fun formatInitPart(endSegmentNumber: Long): ByteArray =
        umpPart(
            UMPPartId.FORMAT_INITIALIZATION_METADATA,
            FormatInitializationMetadata.newBuilder()
                .setVideoId("vid-sabr")
                .setFormatId(FormatId.newBuilder().setItag(140).setLastModified(1L).build())
                .setEndTimeMs(15_000L)
                .setEndSegmentNumber(endSegmentNumber)
                .build()
                .toByteArray(),
        )

    private fun mediaSegmentPart(
        headerId: Int,
        seq: Long,
        isInit: Boolean,
        text: String,
    ): ByteArray {
        val payload = text.toByteArray()
        val header =
            MediaHeader.newBuilder()
                .setVideoId("vid-sabr")
                .setHeaderId(headerId)
                .setItag(140)
                .setFormatId(FormatId.newBuilder().setItag(140).setLastModified(1L).build())
                .setSequenceNumber(seq)
                .setIsInitSeg(isInit)
                .setDurationMs(if (isInit) 0L else 5_000L)
                .setContentLength(payload.size.toLong())
                .build()
                .toByteArray()
        return concat(
            umpPart(UMPPartId.MEDIA_HEADER, header),
            umpPart(UMPPartId.MEDIA, concat(encodeVarint(headerId), payload)),
            umpPart(UMPPartId.MEDIA_END, encodeVarint(headerId)),
        )
    }

    @Test
    fun `downloads all segments up to and including endSegmentNumber before DownloadComplete`() =
        runBlocking {
            val rep = testRep()
            val sabrClient =
                SabrClient(
                    videoId = "vid-sabr",
                    url = "https://example.com/sabr",
                    ustreamerConfig = ByteString.EMPTY,
                    transportContext =
                        StreamTransportContext(videoId = "vid-sabr", httpClient = mockClient(3L)),
                )
            sabrClient.selectFormat(rep)

            val item = testItem()
            val sink = Buffer()
            val provider =
                SabrDownloadProvider(
                    sabrClient = sabrClient,
                    streamRepresentation = rep,
                    hasPartialBytes = { false },
                    persistProgress = {},
                )

            val r1 = provider.downloadNextChunk(item, sink)
            assertTrue(r1 is DownloadProgressResult.Progressed)
            assertEquals(2L, item.sabrNextSegmentNumber)

            val r2 = provider.downloadNextChunk(item, sink)
            assertTrue(r2 is DownloadProgressResult.Progressed)
            assertEquals(3L, item.sabrNextSegmentNumber)

            val r3 = provider.downloadNextChunk(item, sink)
            assertEquals(DownloadProgressResult.DownloadComplete, r3)
            assertEquals(4L, item.sabrNextSegmentNumber)
            assertArrayEquals("INIT|SEG1|SEG2|SEG3|".toByteArray(), sink.readByteArray())
        }

    @Test
    fun `resuming partial download skips duplicate initSegment and continues at sabrNextSegmentNumber`() =
        runBlocking {
            val rep = testRep()
            val client = mockClient(3L)

            val firstClient =
                SabrClient(
                    videoId = "vid-sabr",
                    url = "https://example.com/sabr",
                    ustreamerConfig = ByteString.EMPTY,
                    transportContext =
                        StreamTransportContext(videoId = "vid-sabr", httpClient = client),
                )
            firstClient.selectFormat(rep)
            val item = testItem()
            val sink = Buffer()
            val firstProvider =
                SabrDownloadProvider(
                    sabrClient = firstClient,
                    streamRepresentation = rep,
                    hasPartialBytes = { false },
                    persistProgress = {},
                )
            assertTrue(
                firstProvider.downloadNextChunk(item, sink) is DownloadProgressResult.Progressed,
            )
            assertEquals(2L, item.sabrNextSegmentNumber)

            val resumedClient =
                SabrClient(
                    videoId = "vid-sabr",
                    url = "https://example.com/sabr",
                    ustreamerConfig = ByteString.EMPTY,
                    transportContext =
                        StreamTransportContext(videoId = "vid-sabr", httpClient = client),
                )
            resumedClient.selectFormat(rep)
            val resumedProvider =
                SabrDownloadProvider(
                    sabrClient = resumedClient,
                    streamRepresentation = rep,
                    hasPartialBytes = { true },
                    persistProgress = {},
                )

            assertTrue(
                resumedProvider.downloadNextChunk(item, sink) is DownloadProgressResult.Progressed,
            )
            assertEquals(
                DownloadProgressResult.DownloadComplete,
                resumedProvider.downloadNextChunk(item, sink),
            )
            assertArrayEquals("INIT|SEG1|SEG2|SEG3|".toByteArray(), sink.readByteArray())
        }

    @Test
    fun `flushes buffered sink before persisting sabrNextSegmentNumber`() = runBlocking {
        val rep = testRep()
        val sabrClient =
            SabrClient(
                videoId = "vid-sabr",
                url = "https://example.com/sabr",
                ustreamerConfig = ByteString.EMPTY,
                transportContext =
                    StreamTransportContext(videoId = "vid-sabr", httpClient = mockClient(1L)),
            )
        sabrClient.selectFormat(rep)

        val path = Files.createTempFile("sabr-flush-test-", ".bin")
        path.toFile().deleteOnExit()
        val item = testItem().copy(path = path.toString())

        var bytesOnDiskDuringPersist = ByteArray(0)
        val provider =
            SabrDownloadProvider(
                sabrClient = sabrClient,
                streamRepresentation = rep,
                hasPartialBytes = { false },
                persistProgress = { bytesOnDiskDuringPersist = Files.readAllBytes(path) },
            )

        path.sink(StandardOpenOption.APPEND).buffer().use { sink ->
            assertEquals(
                DownloadProgressResult.DownloadComplete,
                provider.downloadNextChunk(item, sink),
            )
        }

        assertArrayEquals("INIT|SEG1|".toByteArray(), bytesOnDiskDuringPersist)
    }

    private fun umpPart(type: UMPPartId, payload: ByteArray): ByteArray =
        concat(encodeVarint(type.number), encodeVarint(payload.size), payload)

    private fun encodeVarint(value: Int): ByteArray = byteArrayOf(value.toByte())

    private fun concat(vararg parts: ByteArray): ByteArray {
        val out = ByteArrayOutputStream()
        for (p in parts) out.write(p)
        return out.toByteArray()
    }
}
