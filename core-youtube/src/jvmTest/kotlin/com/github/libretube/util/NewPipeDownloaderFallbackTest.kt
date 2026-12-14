package com.github.libretube.util

import java.nio.charset.StandardCharsets
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.schabi.newpipe.extractor.downloader.Request

@Suppress("LongMethod")
class NewPipeDownloaderFallbackTest {
    private val downloader = NewPipeDownloaderImpl()

    @Test
    fun `metadata-only player requests skip fallback and preserve recorded User-Agent`() {
        val seenRequests = mutableListOf<String>()
        val fakeClient =
            OkHttpClient.Builder()
                .addInterceptor { chain ->
                    val req = chain.request()
                    val url = req.url.toString()
                    seenRequests.add(url)
                    val body =
                        if (url.contains("fields=")) {
                            """{"videoDetails":{"videoId":"vid_meta"}}"""
                        } else {
                            """{"playabilityStatus":{"status":"OK"},"streamingData":{"adaptiveFormats":[{"itag":140,"url":"https://rr1---sn-test.googlevideo.com/videoplayback?id=vid_meta"}]}}"""
                        }
                    Response.Builder()
                        .request(req)
                        .protocol(Protocol.HTTP_2)
                        .code(200)
                        .message("OK")
                        .body(body.toResponseBody("application/json".toMediaType()))
                        .build()
                }
                .build()

        val testDownloader = NewPipeDownloaderImpl(fakeClient)
        val visionOsPayload =
            """{"context":{"client":{"clientName":"VISIONOS","clientVersion":"1.02","hl":"en","gl":"US"}},"videoId":"vid_meta"}"""
                .toByteArray(StandardCharsets.UTF_8)
        testDownloader.execute(
            Request.Builder()
                .post(
                    "https://www.youtube.com/youtubei/v1/player?prettyPrint=false",
                    visionOsPayload,
                )
                .build(),
        )
        assertEquals(
            NewPipeDownloaderImpl.VISIONOS_USER_AGENT,
            testDownloader.recordedUserAgent("vid_meta"),
        )

        seenRequests.clear()
        val webMetadataPayload =
            """{"context":{"client":{"clientName":"WEB","clientVersion":"2.20260101.00.00","hl":"en","gl":"US"}},"videoId":"vid_meta"}"""
                .toByteArray(StandardCharsets.UTF_8)
        val metaUrl =
            "https://www.youtube.com/youtubei/v1/player?prettyPrint=false&\$fields=microformat,videoDetails.thumbnail.thumbnails,videoDetails.videoId"
        testDownloader.execute(Request.Builder().post(metaUrl, webMetadataPayload).build())

        assertEquals(1, seenRequests.size)
        assertEquals(
            NewPipeDownloaderImpl.VISIONOS_USER_AGENT,
            testDownloader.recordedUserAgent("vid_meta"),
        )
    }

    @Test
    fun `fallback payload builders strip primary client fields and serviceIntegrityDimensions`() {
        val original =
            Json.parseToJsonElement(
                    """
                    {
                      "context": {
                        "client": {
                          "clientName": "VISIONOS",
                          "clientVersion": "1.02",
                          "deviceMake": "Apple",
                          "deviceModel": "RealityDevice14,1",
                          "visitorData": "vision_visitor",
                          "browserName": "Safari",
                          "hl": "fr",
                          "gl": "FR"
                        }
                      },
                      "serviceIntegrityDimensions": {"poToken": "stale_pot"},
                      "videoId": "vid_clean"
                    }
                    """
                        .trimIndent(),
                )
                .jsonObject

        val kids = downloader.buildAndroidKidsClientPayload(original)!!
        assertNull(kids["serviceIntegrityDimensions"])
        val kidsClient = kids["context"]!!.jsonObject["client"]!!.jsonObject
        assertEquals("ANDROID_KIDS", kidsClient["clientName"]?.jsonPrimitive?.content)
        assertNull(kidsClient["deviceMake"])
        assertNull(kidsClient["deviceModel"])
        assertNull(kidsClient["visitorData"])
        assertNull(kidsClient["browserName"])
        assertEquals("fr", kidsClient["hl"]?.jsonPrimitive?.content)
        assertEquals("FR", kidsClient["gl"]?.jsonPrimitive?.content)

        val ios = downloader.buildIosClientPayload(original, "ios_visitor")!!
        assertNull(ios["serviceIntegrityDimensions"])
        val iosClient = ios["context"]!!.jsonObject["client"]!!.jsonObject
        assertEquals("IOS", iosClient["clientName"]?.jsonPrimitive?.content)
        assertEquals("ios_visitor", iosClient["visitorData"]?.jsonPrimitive?.content)
        assertNull(iosClient["browserName"])
        assertEquals("fr", iosClient["hl"]?.jsonPrimitive?.content)

        val vr = downloader.buildAndroidVrClientPayload(original)!!
        assertNull(vr["serviceIntegrityDimensions"])
        val vrClient = vr["context"]!!.jsonObject["client"]!!.jsonObject
        assertEquals("ANDROID_VR", vrClient["clientName"]?.jsonPrimitive?.content)
        assertEquals("Quest 3", vrClient["deviceModel"]?.jsonPrimitive?.content)
        assertNull(vrClient["visitorData"])
        assertNull(vrClient["browserName"])
        assertEquals("fr", vrClient["hl"]?.jsonPrimitive?.content)
    }

    @Test
    fun `ANDROID_VR fallback succeeds when ANDROID_KIDS is unplayable without calling IOS`() {
        val seenUserAgents = mutableListOf<String?>()
        val fakeClient =
            OkHttpClient.Builder()
                .addInterceptor { chain ->
                    val req = chain.request()
                    val ua = req.header("User-Agent")
                    seenUserAgents.add(ua)
                    val body =
                        when (ua) {
                            NewPipeDownloaderImpl.ANDROID_VR_USER_AGENT ->
                                """{"playabilityStatus":{"status":"OK"},"streamingData":{"adaptiveFormats":[{"itag":251,"url":"https://rr1---sn-test.googlevideo.com/videoplayback?c=ANDROID_VR&id=vid_vr"}]}}"""
                            else -> """{"playabilityStatus":{"status":"UNPLAYABLE"}}"""
                        }
                    Response.Builder()
                        .request(req)
                        .protocol(Protocol.HTTP_2)
                        .code(200)
                        .message("OK")
                        .body(body.toResponseBody("application/json".toMediaType()))
                        .build()
                }
                .build()

        val testDownloader = NewPipeDownloaderImpl(fakeClient)
        val payload =
            """{"context":{"client":{"clientName":"WEB","clientVersion":"2.20260101.00.00","hl":"en","gl":"US"}},"videoId":"vid_vr"}"""
                .toByteArray(StandardCharsets.UTF_8)

        val resp =
            testDownloader.execute(
                Request.Builder()
                    .post("https://www.youtube.com/youtubei/v1/player?prettyPrint=false", payload)
                    .build(),
            )
        assertTrue(resp.responseBody().contains("vid_vr"))
        assertEquals(
            listOf(
                NewPipeDownloaderImpl.USER_AGENT,
                NewPipeDownloaderImpl.ANDROID_KIDS_USER_AGENT,
                NewPipeDownloaderImpl.ANDROID_VR_USER_AGENT,
            ),
            seenUserAgents,
        )
        assertEquals(
            NewPipeDownloaderImpl.ANDROID_VR_USER_AGENT,
            testDownloader.recordedUserAgent("vid_vr"),
        )
    }

    @Test
    fun `non-200 primary player response triggers fallback and failed iOS fallback clears cached visitorData`() {
        var visitorCalls = 0
        var iosShouldFail = true
        val fakeClient =
            OkHttpClient.Builder()
                .addInterceptor { chain ->
                    val req = chain.request()
                    val url = req.url.toString()
                    val ua = req.header("User-Agent")
                    when {
                        url.contains("/youtubei/v1/visitor_id") -> {
                            visitorCalls++
                            Response.Builder()
                                .request(req)
                                .protocol(Protocol.HTTP_2)
                                .code(200)
                                .message("OK")
                                .body(
                                    """{"responseContext":{"visitorData":"ios_v_$visitorCalls"}}"""
                                        .toResponseBody("application/json".toMediaType()),
                                )
                                .build()
                        }
                        ua == NewPipeDownloaderImpl.IOS_USER_AGENT -> {
                            val code = if (iosShouldFail) 500 else 200
                            val body =
                                if (iosShouldFail) {
                                    "error"
                                } else {
                                    """{"playabilityStatus":{"status":"OK"},"streamingData":{"adaptiveFormats":[{"itag":140,"url":"https://rr1---sn-test.googlevideo.com/videoplayback?id=vid_500"}]}}"""
                                }
                            Response.Builder()
                                .request(req)
                                .protocol(Protocol.HTTP_2)
                                .code(code)
                                .message("Resp")
                                .body(body.toResponseBody("application/json".toMediaType()))
                                .build()
                        }
                        ua == NewPipeDownloaderImpl.ANDROID_KIDS_USER_AGENT -> {
                            Response.Builder()
                                .request(req)
                                .protocol(Protocol.HTTP_2)
                                .code(200)
                                .message("OK")
                                .body(
                                    """{"playabilityStatus":{"status":"UNPLAYABLE"}}"""
                                        .toResponseBody("application/json".toMediaType()),
                                )
                                .build()
                        }
                        else -> {
                            Response.Builder()
                                .request(req)
                                .protocol(Protocol.HTTP_2)
                                .code(500)
                                .message("Server Error")
                                .body("not-json".toResponseBody("text/plain".toMediaType()))
                                .build()
                        }
                    }
                }
                .build()

        val testDownloader = NewPipeDownloaderImpl(fakeClient)
        val payload =
            """{"context":{"client":{"clientName":"WEB","clientVersion":"2.20260101.00.00","hl":"en","gl":"US"}},"videoId":"vid_500"}"""
                .toByteArray(StandardCharsets.UTF_8)

        val firstResp =
            testDownloader.execute(
                Request.Builder()
                    .post("https://www.youtube.com/youtubei/v1/player?prettyPrint=false", payload)
                    .build(),
            )
        assertEquals(500, firstResp.responseCode())
        assertEquals(1, visitorCalls)

        iosShouldFail = false
        val secondResp =
            testDownloader.execute(
                Request.Builder()
                    .post("https://www.youtube.com/youtubei/v1/player?prettyPrint=false", payload)
                    .build(),
            )
        assertEquals(200, secondResp.responseCode())
        assertTrue(secondResp.responseBody().contains("vid_500"))
        assertEquals(2, visitorCalls)
    }
}
