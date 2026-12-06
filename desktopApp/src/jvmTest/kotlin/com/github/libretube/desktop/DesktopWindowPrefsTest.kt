package com.github.libretube.desktop

import java.awt.Rectangle
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class DesktopWindowPrefsTest {
    private val primaryScreen = listOf(Rectangle(0, 0, 1920, 1080))

    @Test
    fun `clampWindowBounds keeps valid on-screen bounds and clamps minimum size`() {
        val valid =
            DesktopWindowPrefs.clampWindowBounds(
                SavedWindowBounds(1280, 800, 120, 80, false),
                primaryScreen,
            )
        assertEquals(SavedWindowBounds(1280, 800, 120, 80, false), valid)

        val tooSmall =
            DesktopWindowPrefs.clampWindowBounds(
                SavedWindowBounds(300, 200, 50, 50, true),
                primaryScreen,
            )
        assertEquals(
            SavedWindowBounds(
                DesktopWindowPrefs.MinWidth,
                DesktopWindowPrefs.MinHeight,
                50,
                50,
                true,
            ),
            tooSmall,
        )
    }

    @Test
    fun `clampWindowBounds resets off-screen coordinates to centered default`() {
        val offScreen =
            DesktopWindowPrefs.clampWindowBounds(
                SavedWindowBounds(1100, 760, 5000, 3000, false),
                primaryScreen,
            )
        assertEquals(DesktopWindowPrefs.DefaultWidth, offScreen.width)
        assertEquals(DesktopWindowPrefs.DefaultHeight, offScreen.height)
        assertNull(offScreen.x)
        assertNull(offScreen.y)
    }
}
