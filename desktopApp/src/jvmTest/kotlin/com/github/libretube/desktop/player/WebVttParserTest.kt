package com.github.libretube.desktop.player

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class WebVttParserTest {
    @Test
    fun `parses timed cues and strips tags`() {
        val cues =
            WebVttParser.parse(
                """
                WEBVTT

                00:00:01.000 --> 00:00:03.500
                <c>Hello</c> world

                00:00:04.000 --> 00:00:06.000
                Line one
                Line two
                """
                    .trimIndent(),
            )
        assertEquals(2, cues.size)
        assertEquals(1_000L, cues[0].startMs)
        assertEquals(3_500L, cues[0].endMs)
        assertEquals("Hello world", cues[0].text)
        assertEquals("Line one\nLine two", cues[1].text)
        assertEquals(cues[0], WebVttParser.cueAt(cues, 2_000))
        assertNull(WebVttParser.cueAt(cues, 3_500))
    }

    @Test
    fun `parses hour timestamps`() {
        val cues =
            WebVttParser.parse(
                """
                WEBVTT

                01:02:03.400 --> 01:02:05.000
                Later
                """
                    .trimIndent(),
            )
        assertEquals(3_723_400L, cues.single().startMs)
    }
}
