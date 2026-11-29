package com.github.libretube.player

import android.net.Uri
import androidx.media3.common.C
import androidx.media3.datasource.DataSpec
import com.github.libretube.api.obj.PipedStream
import com.github.libretube.api.obj.Streams
import com.github.libretube.player.manifest.Representation
import com.github.libretube.player.manifest.SabrManifest
import com.github.libretube.player.parser.PlaybackRequest
import com.github.libretube.player.parser.SabrClient
import com.google.protobuf.ByteString
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.util.Base64
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import video_streaming.FormatInitializationMetadataOuterClass.FormatInitializationMetadata
import video_streaming.MediaHeaderOuterClass.MediaHeader
import video_streaming.UmpPartId.UMPPartId

@Suppress("LongMethod") // end-to-end data source scenario
@RunWith(RobolectricTestRunner::class)
@Config(application = android.app.Application::class)
class SabrAndroidAdapterTest {
    @Test
    fun `SabrManifest and Representation bridge Media3 types and SabrStreamManifest`() {
        val cfg = Base64.getUrlEncoder().withoutPadding().encodeToString("cfg-bytes".toByteArray())
        val streams =
            Streams(
                title = "SABR Test",
                description = "",
                uploader = "Uploader",
                uploaderUrl = "UC_TEST",
                thumbnailUrl = "",
                category = "Education",
                uploaderVerified = false,
                duration = 120,
                serverAbrStreamingUrl = "https://example.com/sabr?v=abc",
                videoPlaybackUstreamerConfig = cfg,
                videoStreams =
                    listOf(
                        PipedStream(
                            itag = 137,
                            mimeType = "video/mp4",
                            codec = "avc1.640028",
                            bitrate = 2_000_000,
                            fps = 30,
                            width = 1920,
                            height = 1080,
                            lastModified = 10L,
                        ),
                    ),
                audioStreams =
                    listOf(
                        PipedStream(
                            itag = 140,
                            mimeType = "audio/mp4",
                            codec = "mp4a.40.2",
                            bitrate = 128_000,
                            audioTrackId = "en-US",
                            audioTrackType = "original",
                            lastModified = 20L,
                        ),
                    ),
            )

        val manifest = SabrManifest("vid-123", streams)
        assertEquals("vid-123", manifest.streamManifest.videoId)
        assertEquals(
            "https://example.com/sabr?v=abc",
            manifest.streamManifest.serverAbrStreamingUrl,
        )
        assertEquals(120_000L, manifest.durationMs)
        assertEquals(2, manifest.adaptationSets.size)

        val audioRep = Representation(streams.audioStreams.first())
        assertEquals(C.ROLE_FLAG_MAIN, audioRep.format.roleFlags)
        assertEquals(140, audioRep.formatId().itag)
        assertTrue(audioRep.toSabrRepresentation().format.isAudio)
    }

    @Test
    fun `SabrDataSource opens reads and reports EOF and wraps failures`() {
        val payload = "hello-sabr-chunk".toByteArray()
        val body = buildUmpSegment(videoId = "vid-ds", itag = 140, seq = 0L, payload = payload)
        val okClient =
            OkHttpClient.Builder()
                .addInterceptor { chain ->
                    Response.Builder()
                        .request(chain.request())
                        .protocol(Protocol.HTTP_1_1)
                        .code(200)
                        .message("OK")
                        .body(body.toResponseBody("application/vnd.yt-ump".toMediaType()))
                        .build()
                }
                .build()

        val client =
            SabrClient(
                videoId = "vid-ds",
                url = "https://example.com/sabr",
                ustreamerConfig = ByteString.copyFromUtf8("cfg"),
                transportContext =
                    StreamTransportContext(videoId = "vid-ds", httpClient = okClient),
            )
        val rep =
            Representation(
                PipedStream(
                    itag = 140,
                    mimeType = "audio/mp4",
                    codec = "mp4a.40.2",
                    lastModified = 1L,
                    durationMs = 10_000L,
                ),
            )
        client.selectFormat(rep.toSabrRepresentation())

        val dataSource = SabrDataSource.Factory(client).createDataSource()
        assertNull(dataSource.uri)
        val spec =
            DataSpec.Builder()
                .setUri(Uri.parse("https://example.com/sabr"))
                .setCustomData(PlaybackRequest.initRequest(rep.formatId(), 0L, 1.0f))
                .build()

        val size = dataSource.open(spec)
        assertEquals(payload.size.toLong(), size)
        assertEquals(Uri.parse("https://example.com/sabr"), dataSource.uri)
        assertEquals(0, dataSource.read(ByteArray(4), 0, 0))

        val out = ByteArray(payload.size)
        assertEquals(payload.size, dataSource.read(out, 0, out.size))
        assertArrayEquals(payload, out)
        assertEquals(C.RESULT_END_OF_INPUT, dataSource.read(out, 0, 1))
        dataSource.close()
        assertNull(dataSource.uri)

        val failingClient =
            SabrClient(
                videoId = "vid-ds",
                url = "https://example.com/sabr",
                ustreamerConfig = ByteString.copyFromUtf8("cfg"),
                transportContext =
                    StreamTransportContext(
                        videoId = "vid-ds",
                        httpClient =
                            OkHttpClient.Builder()
                                .addInterceptor { _ -> throw IllegalStateException("boom") }
                                .build(),
                    ),
            )
        assertThrows(IOException::class.java) {
            SabrDataSource(failingClient).open(spec)
        }
    }

    private fun buildUmpSegment(
        videoId: String,
        itag: Int,
        seq: Long,
        payload: ByteArray,
    ): ByteArray {
        val initMeta =
            FormatInitializationMetadata.newBuilder()
                .setFormatId(
                    misc.Common.FormatId.newBuilder().setItag(itag).setLastModified(1L).build(),
                )
                .setEndSegmentNumber(1L)
                .setEndTimeMs(10_000L)
                .build()
                .toByteArray()
        val header =
            MediaHeader.newBuilder()
                .setVideoId(videoId)
                .setHeaderId(1)
                .setItag(itag)
                .setSequenceNumber(seq)
                .setIsInitSeg(seq == 0L)
                .setContentLength(payload.size.toLong())
                .setDurationMs(5_000L)
                .build()
                .toByteArray()

        val out = ByteArrayOutputStream()
        writePart(out, UMPPartId.FORMAT_INITIALIZATION_METADATA.number, initMeta)
        writePart(out, UMPPartId.MEDIA_HEADER.number, header)
        writePart(out, UMPPartId.MEDIA.number, byteArrayOf(1) + payload)
        writePart(out, UMPPartId.MEDIA_END.number, byteArrayOf(1))
        return out.toByteArray()
    }

    private fun writePart(out: ByteArrayOutputStream, partType: Int, payload: ByteArray) {
        writeVarint(out, partType)
        writeVarint(out, payload.size)
        out.write(payload)
    }

    private fun writeVarint(out: ByteArrayOutputStream, value: Int) {
        if (value < 128) {
            out.write(value)
        } else {
            out.write(0x80 or (value and 0x3F))
            out.write(value ushr 6)
        }
    }
}
