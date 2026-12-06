package com.github.libretube.transcript

import com.github.libretube.api.obj.Subtitle
import java.io.IOException
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlinx.coroutines.test.runTest
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer

class TranscriptLoaderTest {
    private fun loaderWithPayload(raw: String): TranscriptLoader = TranscriptLoader { _ -> raw }

    @Test
    fun `parses TTML with begin end dur offset times br tags and entities`() = runTest {
        val ttml =
            """
            <?xml version="1.0" encoding="utf-8"?>
            <tt xmlns="http://www.w3.org/ns/ttml" xmlns:ttp="http://www.w3.org/ns/ttml#parameter" ttp:tickRate="1000">
              <body>
                <div>
                  <p begin="00:00:01.200" end="00:00:03.500">Hello &amp; welcome<br/>to <span>Tubik</span>.</p>
                  <p begin="4.5s" dur="2000ms">Literal &lt;tag&gt; &quot;quoted&quot; &#39;ok&#x27;!</p>
                </div>
              </body>
            </tt>
            """
                .trimIndent()
        val subtitle =
            Subtitle(url = "https://example.test/sub.ttml", mimeType = "application/ttml+xml")
        val loader = loaderWithPayload(ttml)

        assertEquals(
            """
            [00:01] Hello & welcome to Tubik.
            [00:04] Literal <tag> "quoted" 'ok'!
            """
                .trimIndent(),
            loader.loadTranscript(subtitle, includeTimestamps = true),
        )
        assertEquals(
            """
            Hello & welcome to Tubik.
            Literal <tag> "quoted" 'ok'!
            """
                .trimIndent(),
            loader.loadTranscript(subtitle, includeTimestamps = false),
        )
    }

    @Test
    fun `parses YouTube srv3 and srv1 timedtext XML`() = runTest {
        val srv3 =
            """
            <timedtext format="3">
              <body>
                <p t="500" d="1500"><s>First </s><s>line</s></p>
                <p t="3605000" d="2000">After one hour</p>
              </body>
            </timedtext>
            """
                .trimIndent()
        val loader = loaderWithPayload(srv3)
        val subtitle = Subtitle(url = "https://example.test/srv3", mimeType = "text/xml")

        assertEquals(
            """
            [00:00:00] First line
            [01:00:05] After one hour
            """
                .trimIndent(),
            loader.loadTranscript(subtitle, includeTimestamps = true),
        )

        val srv1 =
            """
            <transcript>
              <text start="12.4" dur="2.1">Line&nbsp;one</text>
              <text start="15.0" dur="1.5">Line two</text>
            </transcript>
            """
                .trimIndent()
        assertEquals(
            "Line one\nLine two",
            loaderWithPayload(srv1)
                .loadTranscript(
                    Subtitle(url = "https://example.test/srv1"),
                    includeTimestamps = false,
                ),
        )
    }

    @Test
    fun `parses WebVTT and SRT stripping inline styling tags and metadata`() = runTest {
        val vtt =
            """
            WEBVTT
            Kind: captions
            Language: en

            NOTE This comment should be ignored

            00:00:01.000 --> 00:00:03.000 align:start position:0%
            <v Speaker><i>Hello</i> <00:00:01.500><c>world</c></v>

            00:00:04.000 --> 00:00:06.000
            Second line
            """
                .trimIndent()
        val vttOut =
            loaderWithPayload(vtt)
                .loadTranscript(
                    Subtitle(url = "https://example.test/sub.vtt", mimeType = "text/vtt"),
                    true,
                )
        assertEquals("[00:01] Hello world\n[00:04] Second line", vttOut)

        val srt =
            """
            1
            00:00:02,500 --> 00:00:05,000
            <font color="#ffffff">First SRT line</font>

            2
            00:00:06,000 --> 00:00:08,000
            Second SRT line
            """
                .trimIndent()
        val srtOut =
            loaderWithPayload(srt)
                .loadTranscript(
                    Subtitle(
                        url = "https://example.test/sub.srt",
                        mimeType = "application/x-subrip",
                    ),
                    false,
                )
        assertEquals("First SRT line\nSecond SRT line", srtOut)
    }

    @Test
    fun `deduplicates rolling auto-generated captions and progressive prefixes`() = runTest {
        val vtt =
            """
            WEBVTT

            00:00:01.000 --> 00:00:02.000
            hello

            00:00:02.000 --> 00:00:03.000
            hello world

            00:00:03.000 --> 00:00:04.000
            hello world
            second phrase

            00:00:04.000 --> 00:00:05.000
            second phrase
            third phrase

            00:00:05.000 --> 00:00:06.000
            hello world
            """
                .trimIndent()
        val out =
            loaderWithPayload(vtt)
                .loadTranscript(
                    Subtitle(url = "https://example.test/auto.vtt"),
                    includeTimestamps = false,
                )
        assertEquals(
            """
            hello world
            second phrase
            third phrase
            hello world
            """
                .trimIndent(),
            out,
        )
    }

    @Test
    fun `empty or malformed payloads throw EmptyTranscriptException`() = runTest {
        val subtitle = Subtitle(url = "https://example.test/bad.vtt")
        assertFailsWith<EmptyTranscriptException> {
            loaderWithPayload("   \n\n  ").loadTranscript(subtitle, includeTimestamps = false)
        }
        assertFailsWith<EmptyTranscriptException> {
            loaderWithPayload("not a subtitle format at all")
                .loadTranscript(subtitle, includeTimestamps = true)
        }
    }

    @Test
    fun `fetches over HTTP via MockWebServer and fails on HTTP error`() = runTest {
        MockWebServer().use { server ->
            server.enqueue(
                MockResponse()
                    .setResponseCode(200)
                    .setBody(
                        """
                        WEBVTT

                        00:00:01.000 --> 00:00:02.000
                        From server
                        """
                            .trimIndent(),
                    ),
            )
            server.enqueue(MockResponse().setResponseCode(404))
            val loader = TranscriptLoader()

            val okUrl = server.url("/sub.vtt").toString()
            assertEquals(
                "[00:01] From server",
                loader.loadTranscript(
                    Subtitle(url = okUrl, mimeType = "text/vtt"),
                    includeTimestamps = true,
                ),
            )

            val errUrl = server.url("/missing.vtt").toString()
            assertFailsWith<IOException> {
                loader.loadTranscript(Subtitle(url = errUrl), includeTimestamps = false)
            }
        }
    }

    @Test
    fun `reads offline local file paths and file URIs`() = runTest {
        val tempFile = Files.createTempFile("tubik-sub-", ".vtt")
        try {
            Files.writeString(
                tempFile,
                """
                WEBVTT

                00:00:05.000 --> 00:00:07.000
                Offline caption
                """
                    .trimIndent(),
            )
            val loader = TranscriptLoader()
            assertEquals(
                "[00:05] Offline caption",
                loader.loadTranscript(
                    Subtitle(url = tempFile.toString()),
                    includeTimestamps = true,
                ),
            )
            assertEquals(
                "Offline caption",
                loader.loadTranscript(
                    Subtitle(url = tempFile.toUri().toString()),
                    includeTimestamps = false,
                ),
            )
        } finally {
            Files.deleteIfExists(tempFile)
        }

        assertFailsWith<IOException> {
            TranscriptLoader()
                .loadTranscript(Subtitle(url = "/nonexistent/tubik_missing_sub.vtt"), false)
        }
    }
}
