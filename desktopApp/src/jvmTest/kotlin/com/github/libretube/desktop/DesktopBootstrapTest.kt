package com.github.libretube.desktop

import com.github.libretube.api.AllowlistMediaServiceRepository
import com.github.libretube.api.MediaServiceRepository
import com.github.libretube.util.AccessControl
import com.github.libretube.util.PinPromptAdapter
import com.github.libretube.util.PolicyChange
import com.github.libretube.util.SettingsAccessControlStorage
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.Paths
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class DesktopBootstrapTest {
    private val dir: Path = Files.createTempDirectory("tubik-desktop")

    @After
    fun tearDown() {
        MediaServiceRepository.resetForTesting()
        dir.toFile().deleteRecursively()
    }

    private fun accessControlAfterStart(): AccessControl {
        DesktopBootstrap(DesktopPaths(dir)).install()
        return AccessControl(SettingsAccessControlStorage())
    }

    @Test
    fun `every lookup goes through the Allowlist`() {
        DesktopBootstrap(DesktopPaths(dir)).install()
        MediaServiceRepository.resetForTesting()

        assertTrue(MediaServiceRepository.instance is AllowlistMediaServiceRepository)
    }

    @Test
    fun `the Parent PIN and Allowlist survive a restart`() {
        val first = accessControlAfterStart()
        assertTrue(first.setPin("2468"))
        first.apply(PolicyChange.SetAllowlist(true), AlwaysApprove)

        val second = accessControlAfterStart()
        assertTrue(second.checkPin("2468"))
        assertFalse(second.checkPin("1357"))
        assertTrue(second.policy.allowlistEnabled)
    }

    @Test
    fun `the PIN hash is kept out of the general settings file`() {
        accessControlAfterStart().setPin("2468")

        val paths = DesktopPaths(dir)
        assertTrue(Files.readString(paths.authSettings).isNotBlank())
        assertFalse(Files.readString(paths.settings).contains("2468"))
    }

    @Test
    fun `the database opens in the data directory`() {
        val bootstrap = DesktopBootstrap(DesktopPaths(dir))
        val count = runBlocking { bootstrap.database.localSubscriptionDao().getAll().size }

        assertEquals(0, count)
        assertTrue(Files.exists(DesktopPaths(dir).database))
    }

    @Test
    fun `each OS keeps data in its usual place`() {
        val env = mapOf("APPDATA" to """C:\Users\kid\AppData\Roaming""")
        assertEquals(
            Paths.get("""C:\Users\kid\AppData\Roaming""", "Tubik"),
            DesktopPaths.resolve("Windows 11", """C:\Users\kid""", env::get).dataDir,
        )
        assertEquals(
            Paths.get("/Users/kid", "Library", "Application Support", "Tubik"),
            DesktopPaths.resolve("Mac OS X", "/Users/kid", env::get).dataDir,
        )
        assertEquals(
            Paths.get("/home/kid/.local/share/tubik"),
            DesktopPaths.resolve("Linux", "/home/kid") { null }.dataDir,
        )
        assertEquals(
            Paths.get("/data/xdg/tubik"),
            DesktopPaths.resolve("Linux", "/home/kid", mapOf("XDG_DATA_HOME" to "/data/xdg")::get)
                .dataDir,
        )
    }

    @Test
    fun `each OS downloads under Videos or Movies Tubik`() {
        val windows =
            mapOf(
                "USERPROFILE" to """C:\Users\kid""",
                "APPDATA" to """C:\Users\kid\AppData\Roaming""",
            )
        assertEquals(
            Paths.get("""C:\Users\kid""", "Videos", "Tubik"),
            DesktopPaths.resolve("Windows 11", """C:\Users\kid""", windows::get).downloadRoot,
        )
        assertEquals(
            Paths.get("/Users/kid", "Movies", "Tubik"),
            DesktopPaths.resolve("Mac OS X", "/Users/kid") { null }.downloadRoot,
        )
        assertEquals(
            Paths.get("/home/kid", "Videos", "Tubik"),
            DesktopPaths.resolve("Linux", "/home/kid") { null }.downloadRoot,
        )
        assertEquals(
            Paths.get("/media/videos", "Tubik"),
            DesktopPaths.resolve(
                    "Linux",
                    "/home/kid",
                    mapOf("XDG_VIDEOS_DIR" to "/media/videos")::get,
                )
                .downloadRoot,
        )
    }

    @Test
    fun `each OS keeps cache in its usual place`() {
        val windows = mapOf("LOCALAPPDATA" to """C:\Users\kid\AppData\Local""")
        assertEquals(
            Paths.get("""C:\Users\kid\AppData\Local""", "Tubik", "cache"),
            DesktopPaths.resolve("Windows 11", """C:\Users\kid""", windows::get).cacheDir,
        )
        assertEquals(
            Paths.get("/Users/kid", "Library", "Caches", "Tubik"),
            DesktopPaths.resolve("Mac OS X", "/Users/kid") { null }.cacheDir,
        )
        assertEquals(
            Paths.get("/home/kid/.cache/tubik"),
            DesktopPaths.resolve("Linux", "/home/kid") { null }.cacheDir,
        )
        assertEquals(
            Paths.get("/cache/xdg/tubik"),
            DesktopPaths.resolve("Linux", "/home/kid", mapOf("XDG_CACHE_HOME" to "/cache/xdg")::get)
                .cacheDir,
        )
    }

    private object AlwaysApprove : PinPromptAdapter {
        override fun requestPinVerification(onVerified: () -> Unit, onCancelled: () -> Unit) =
            onVerified()
    }
}
