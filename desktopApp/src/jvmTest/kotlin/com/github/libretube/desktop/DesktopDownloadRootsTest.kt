package com.github.libretube.desktop

import com.github.libretube.constants.PreferenceKeys
import com.github.libretube.data.settings.InMemorySettingsStore
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.Paths
import org.junit.Assert.assertEquals
import org.junit.Test

class DesktopDownloadRootsTest {
    @Test
    fun `blank preference falls back to OS default`() {
        val settings = InMemorySettingsStore()
        val osDefault = Paths.get("/videos/Tubik")
        assertEquals(osDefault, DesktopDownloadRoots.effective(settings, osDefault) { true })
    }

    @Test
    fun `whitespace preference falls back to OS default`() {
        val settings = InMemorySettingsStore()
        settings.putString(PreferenceKeys.DESKTOP_DOWNLOAD_LOCATION, "   ")
        val osDefault = Paths.get("/videos/Tubik")
        assertEquals(osDefault, DesktopDownloadRoots.effective(settings, osDefault) { true })
    }

    @Test
    fun `usable preference overrides OS default`() {
        val settings = InMemorySettingsStore()
        val preferred = Paths.get("/custom/downloads")
        settings.putString(PreferenceKeys.DESKTOP_DOWNLOAD_LOCATION, preferred.toString())
        val osDefault = Paths.get("/videos/Tubik")
        assertEquals(preferred, DesktopDownloadRoots.effective(settings, osDefault) { true })
    }

    @Test
    fun `unusable preference falls back to OS default`() {
        val settings = InMemorySettingsStore()
        settings.putString(PreferenceKeys.DESKTOP_DOWNLOAD_LOCATION, "/no/write")
        val osDefault = Paths.get("/videos/Tubik")
        assertEquals(osDefault, DesktopDownloadRoots.effective(settings, osDefault) { false })
    }

    @Test
    fun `isUsable accepts a creatable temp directory`() {
        val dir: Path = Files.createTempDirectory("tubik-dl-root")
        try {
            assertEquals(true, DesktopDownloadRoots.isUsable(dir.resolve("nested")))
        } finally {
            dir.toFile().deleteRecursively()
        }
    }
}
