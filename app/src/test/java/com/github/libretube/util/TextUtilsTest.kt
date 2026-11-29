package com.github.libretube.util

import com.github.libretube.util.TextUtils.parseDurationString
import com.github.libretube.util.TextUtils.toTimeInSeconds
import kotlinx.datetime.LocalDate
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class TextUtilsTest {
    @Test
    fun `parseDurationString and toTimeInSeconds parse numeric, colon, and ISO durations`() {
        assertEquals(42f, "42".parseDurationString())
        assertEquals(90f, "1:30".parseDurationString())
        assertEquals(3661.5f, "1:01:01.5".parseDurationString())
        assertEquals(65f, "PT1M5S".parseDurationString())
        assertNull("not-a-duration".parseDurationString())

        assertEquals(90L, "1:30".toTimeInSeconds())
        assertEquals(42L, "42".toTimeInSeconds())
        assertNull("bad".toTimeInSeconds())
    }

    @Test
    fun `localizeDate formats date without throwing`() {
        val formatted = TextUtils.localizeDate(LocalDate(2026, 3, 15))
        assertTrue(formatted.isNotBlank())
        assertTrue(formatted.contains("2026"))
    }
}
