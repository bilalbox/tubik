package com.github.libretube.desktop

import com.github.libretube.data.settings.InMemorySettingsStore
import java.nio.file.Files
import java.nio.file.Paths
import java.security.MessageDigest
import java.util.Locale
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import okhttp3.Interceptor
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class DesktopUpdaterTest {
    private val manifest =
        DesktopUpdateManifest(
            version = "0.3.3",
            tag = "desktop-v0.3.3",
            downloads =
                mapOf(
                    "windows-msi" to artifact("Tubik-windows-x64.msi", "aaaa"),
                    "windows-zip" to artifact("Tubik-windows-x64.zip", "bbbb"),
                    "linux-deb" to artifact("Tubik-linux-x64.deb", "cccc"),
                    "linux-tar" to artifact("Tubik-linux-x64.tar.gz", "dddd"),
                    "macos-arm64" to artifact("Tubik-macos-arm64.dmg", "eeee"),
                    "macos-x64" to artifact("Tubik-macos-x64.dmg", "ffff"),
                ),
        )

    @Test
    fun `selectArtifact picks platform-appropriate installer per OS and arch`() {
        assertEquals(
            "windows-msi",
            DesktopUpdateInstaller.selectArtifact(manifest, "Windows 11", "amd64", false)?.key,
        )
        assertEquals(
            "linux-deb",
            DesktopUpdateInstaller.selectArtifact(manifest, "Linux", "amd64", true)?.key,
        )
        assertEquals(
            "linux-tar",
            DesktopUpdateInstaller.selectArtifact(manifest, "Linux", "amd64", false)?.key,
        )
        assertEquals(
            "macos-arm64",
            DesktopUpdateInstaller.selectArtifact(manifest, "Mac OS X", "aarch64", false)?.key,
        )
        assertEquals(
            "macos-x64",
            DesktopUpdateInstaller.selectArtifact(manifest, "Mac OS X", "x86_64", false)?.key,
        )
    }

    @Test
    fun `installCommand maps each artifact key and marks windows-msi for exit`() {
        val path = Paths.get("/tmp/Tubik-windows-x64.msi")
        assertEquals(
            listOf("msiexec", "/i", path.toAbsolutePath().toString()),
            DesktopUpdateInstaller.installCommand("windows-msi", path),
        )
        assertTrue(DesktopUpdateInstaller.shouldExitAfterLaunch("windows-msi"))
        assertFalse(DesktopUpdateInstaller.shouldExitAfterLaunch("linux-deb"))
        assertEquals(
            listOf("xdg-open", path.toAbsolutePath().toString()),
            DesktopUpdateInstaller.installCommand("linux-deb", path),
        )
    }

    @Test
    fun `downloadAndInstall verifies sha256 and launches installer`() =
        runTest(UnconfinedTestDispatcher()) {
            val payload = "fake-installer-bytes".toByteArray()
            val sha = sha256Hex(payload)
            val tempDir = Files.createTempDirectory("tubik-updater-test")
            try {
                val client = fakeHttpClient(payload)
                val dispatcher = UnconfinedTestDispatcher(testScheduler)
                val checker =
                    DesktopUpdateChecker(
                        settings = InMemorySettingsStore(),
                        scope = backgroundScope,
                        io = dispatcher,
                        http = client,
                        onAvailable = {},
                    )
                val launched = mutableListOf<List<String>>()
                val notices = mutableListOf<String>()
                val controller =
                    DesktopUpdateController(
                        scope = backgroundScope,
                        updateChecker = checker,
                        updatesDir = tempDir,
                        openWebsite = {},
                        onNotice = notices::add,
                        io = dispatcher,
                        launchProcess = { launched += it },
                        onExitForInstall = {},
                    )
                val single = singlePlatformManifest(sha, payload.size.toLong())
                controller.present(single)
                assertTrue(controller.state is DesktopUpdateUiState.Prompt)

                controller.downloadAndInstall()
                assertEquals(DesktopUpdateUiState.Hidden, controller.state)
                assertEquals(1, launched.size)
            } finally {
                tempDir.toFile().deleteRecursively()
            }
        }

    @Test
    fun `downloadAndInstall surfaces error when sha256 mismatches`() =
        runTest(UnconfinedTestDispatcher()) {
            val payload = "corrupted-bytes".toByteArray()
            val wrongSha = "0".repeat(64)
            val tempDir = Files.createTempDirectory("tubik-updater-mismatch")
            try {
                val client = fakeHttpClient(payload)
                val dispatcher = UnconfinedTestDispatcher(testScheduler)
                val checker =
                    DesktopUpdateChecker(
                        settings = InMemorySettingsStore(),
                        scope = backgroundScope,
                        io = dispatcher,
                        http = client,
                        onAvailable = {},
                    )
                val controller =
                    DesktopUpdateController(
                        scope = backgroundScope,
                        updateChecker = checker,
                        updatesDir = tempDir,
                        openWebsite = {},
                        onNotice = {},
                        io = dispatcher,
                        launchProcess = { error("must not launch") },
                        onExitForInstall = {},
                    )
                val single = singlePlatformManifest(wrongSha, payload.size.toLong())
                controller.present(single)
                controller.downloadAndInstall()
                val err = controller.state as DesktopUpdateUiState.Error
                assertEquals("SHA-256 mismatch", err.message)
            } finally {
                tempDir.toFile().deleteRecursively()
            }
        }

    private fun singlePlatformManifest(sha256: String, size: Long) =
        DesktopUpdateManifest(
            version = "0.3.3",
            tag = "desktop-v0.3.3",
            downloads =
                mapOf(
                    "linux-deb" to
                        DesktopUpdateArtifact(
                            url = "https://tubik-releases.23p.dev/desktop/desktop-v0.3.3/Tubik.deb",
                            sha256 = sha256,
                            size = size,
                            name = "Tubik.deb",
                        ),
                    "windows-msi" to
                        DesktopUpdateArtifact(
                            url = "https://tubik-releases.23p.dev/desktop/desktop-v0.3.3/Tubik.msi",
                            sha256 = sha256,
                            size = size,
                            name = "Tubik.msi",
                        ),
                ),
        )

    private fun artifact(name: String, hexPrefix: String) =
        DesktopUpdateArtifact(
            url = "https://tubik-releases.23p.dev/desktop/desktop-v0.3.3/$name",
            sha256 = hexPrefix.padEnd(64, '0'),
            size = 1024L,
            name = name,
        )

    private fun sha256Hex(bytes: ByteArray): String =
        MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") {
            "%02x".format(Locale.ROOT, it)
        }

    private fun fakeHttpClient(payload: ByteArray): OkHttpClient =
        OkHttpClient.Builder()
            .addInterceptor(
                Interceptor { chain ->
                    Response.Builder()
                        .request(chain.request())
                        .protocol(Protocol.HTTP_1_1)
                        .code(200)
                        .message("OK")
                        .body(payload.toResponseBody("application/octet-stream".toMediaType()))
                        .build()
                },
            )
            .build()
}
