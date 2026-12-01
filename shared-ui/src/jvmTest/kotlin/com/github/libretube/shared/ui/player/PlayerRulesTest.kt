package com.github.libretube.shared.ui.player

import com.github.libretube.api.obj.ChapterSegment
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PlayerRulesTest {
    @Test
    fun `no speed above the Music Removal limit is offered`() {
        val limited = SpeedState(1f, removesMusic = true)
        assertEquals(1.5f, limited.max)
        assertEquals(listOf(0.5f, 1f, 1.25f, 1.5f), limited.suggestions)
        assertEquals(4, limited.steps)
    }

    @Test
    fun `every speed is offered without Music Removal`() {
        val free = SpeedState()
        assertEquals(4f, free.max)
        assertTrue(3f in free.suggestions)
        assertEquals(14, free.steps)
    }

    @Test
    fun `semitones and pitch convert both ways`() {
        assertEquals(2f, Semitones.toPitch(12f))
        for (semitones in listOf(-12f, -1.5f, 0f, 0.25f, 7f)) {
            assertEquals(semitones, Semitones.fromPitch(Semitones.toPitch(semitones)))
        }
    }

    @Test
    fun `only semitones in range are accepted`() {
        assertEquals(1.5f, Semitones.parse(" 1,5"))
        assertEquals(-12f, Semitones.parse("-12"))
        listOf("12.1", "-13", "NaN", "Infinity", "", "two").forEach {
            assertNull(it, Semitones.parse(it))
        }
        assertEquals(12f, Semitones.coerce(13f))
    }

    @Test
    fun `speeds are shown without needless digits`() {
        assertEquals(listOf("1x", "1.25x", "1.33x"), listOf(1f, 1.25f, 1.333f).map(::formatSpeed))
    }

    @Test
    fun `a highlight doesn't end the chapter it is in`() {
        val list =
            ChapterList(
                listOf(
                    ChapterSegment("a", start = 0),
                    ChapterSegment("highlight", start = 30, isHighlight = true),
                    ChapterSegment("b", start = 60),
                    ChapterSegment("end", start = 95, isHighlight = true),
                ),
                videoSeconds = 100,
            )
        assertEquals(listOf(60L, 10L, 40L, 5L), list.chapters.indices.map(list::secondsOf))
    }

    @Test
    fun `an unknown duration is not shown as a negative one`() {
        val list = ChapterList(listOf(ChapterSegment("a", start = 10)), videoSeconds = -1)
        assertEquals(0L, list.secondsOf(0))
    }
}
