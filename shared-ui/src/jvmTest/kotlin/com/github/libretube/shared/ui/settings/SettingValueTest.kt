package com.github.libretube.shared.ui.settings

import com.github.libretube.data.settings.InMemorySettingsStore
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SettingValueTest {
    private val store = InMemorySettingsStore()
    private val seek = FloatTextSetting("seek_increment", 10f, 5f..60f, 5f)

    @Test
    fun `values keep the storage types the rest of the app reads`() {
        BooleanSetting("bool", false).write(store, true)
        StringSetting("time", "12:00").write(store, "08:30")
        seek.write(store, 15f)
        IntTextSetting("buffering_goal", 50).write(store, 80)
        ColorSetting("sponsor_color", 0).write(store, -16711936)

        assertEquals(
            mapOf(
                "bool" to true,
                "time" to "08:30",
                "seek_increment" to "15.0",
                "buffering_goal" to "80",
                "sponsor_color" to -16711936,
            ),
            store.getAll(),
        )
    }

    @Test
    fun `values written by the old screens are read back`() {
        store.putString("seek_increment", "25.0")
        store.putString("buffering_goal", "70")
        store.putInt("sponsor_color", -1)

        assertEquals(25f, seek.read(store))
        assertEquals(70, IntTextSetting("buffering_goal", 50).read(store))
        assertEquals(-1, ColorSetting("sponsor_color", 0).read(store))
    }

    @Test
    fun `missing or unreadable values fall back to the default`() {
        store.putString("seek_increment", "fast")
        store.putString("buffering_goal", "")

        assertEquals(10f, seek.read(store))
        assertEquals(50, IntTextSetting("buffering_goal", 50).read(store))
        assertTrue(BooleanSetting("missing", true).read(store))
        assertEquals("sys", StringSetting("language", "sys").read(store))
    }

    @Test
    fun `slider values stay inside their range`() {
        seek.write(store, 500f)
        assertEquals("60.0", store.getString("seek_increment", ""))

        store.putString("seek_increment", "1")
        assertEquals(5f, seek.read(store))
    }

    @Test
    fun `dependencies can require a switch to be on or off`() {
        val autoFullscreen = BooleanSetting("auto_fullscreen", false)

        assertFalse(Dependency(autoFullscreen).isMet(store))
        assertTrue(Dependency(autoFullscreen, whenOn = false).isMet(store))

        autoFullscreen.write(store, true)
        assertTrue(Dependency(autoFullscreen).isMet(store))
        assertFalse(Dependency(autoFullscreen, whenOn = false).isMet(store))
    }
}
