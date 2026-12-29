package com.github.libretube.desktop

import com.github.libretube.data.settings.InMemorySettingsStore
import java.nio.file.Files
import java.nio.file.Paths
import java.security.MessageDigest
import java.util.Locale
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import okhttp3.Interceptor
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.asResponseBody
import okhttp3.ResponseBody.Companion.toResponseBody
import okio.Buffer
import okio.Source
import okio.Timeout
import okio.buffer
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
    fun `downloadAndInstall with manifest selects artifact and launches directly`() =
        runTest(UnconfinedTestDispatcher()) {
            val payload = "direct-banner-installer".toByteArray()
            val sha = sha256Hex(payload)
            val tempDir = Files.createTempDirectory("tubik-updater-direct-test")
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
                val controller =
                    DesktopUpdateController(
                        scope = backgroundScope,
                        updateChecker = checker,
                        updatesDir = tempDir,
                        openWebsite = { error("must not open website") },
                        onNotice = {},
                        io = dispatcher,
                        launchProcess = { launched += it },
                        onExitForInstall = {},
                    )
                controller.downloadAndInstall(singlePlatformManifest(sha, payload.size.toLong()))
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

    @Test
    fun `cancelling stops the download, and nothing is installed`() {
        val tempDir = Files.createTempDirectory("tubik-updater-cancel-test")
        val scope = CoroutineScope(SupervisorJob())
        try {
            val reads = AtomicInteger()
            val launched = AtomicInteger()
            val checker =
                DesktopUpdateChecker(
                    settings = InMemorySettingsStore(),
                    scope = scope,
                    http = slowHttpClient(reads),
                    onAvailable = {},
                )
            val controller =
                DesktopUpdateController(
                    scope = scope,
                    updateChecker = checker,
                    updatesDir = tempDir,
                    openWebsite = {},
                    onNotice = {},
                    launchProcess = { launched.incrementAndGet() },
                    onExitForInstall = {},
                )
            val payload = ByteArray(SLOW_CHUNKS * SLOW_CHUNK_BYTES)
            controller.downloadAndInstall(
                singlePlatformManifest(sha256Hex(payload), payload.size.toLong()),
            )
            waitUntil { reads.get() > 2 }
            controller.dismiss()
            waitUntil { tempDir.toFile().list().orEmpty().isEmpty() }
            assertEquals(emptyList<String>(), tempDir.toFile().list().orEmpty().toList())
            assertTrue("read ${reads.get()}", reads.get() < SLOW_CHUNKS)
            assertEquals(0, launched.get())
        } finally {
            scope.cancel()
            tempDir.toFile().deleteRecursively()
        }
    }

    private fun waitUntil(condition: () -> Boolean) {
        val deadline = System.currentTimeMillis() + 3_000L
        while (!condition() && System.currentTimeMillis() < deadline) Thread.sleep(5)
    }

    /** Sends zeros for a second. */
    private fun slowHttpClient(reads: AtomicInteger): OkHttpClient {
        val slow =
            object : Source {
                override fun read(sink: Buffer, byteCount: Long): Long {
                    if (reads.incrementAndGet() > SLOW_CHUNKS) return -1L
                    Thread.sleep(10)
                    sink.write(ByteArray(SLOW_CHUNK_BYTES))
                    return SLOW_CHUNK_BYTES.toLong()
                }

                override fun timeout() = Timeout.NONE

                override fun close() = Unit
            }
        return OkHttpClient.Builder()
            .addInterceptor { chain ->
                Response.Builder()
                    .request(chain.request())
                    .protocol(Protocol.HTTP_1_1)
                    .code(200)
                    .message("OK")
                    .body(slow.buffer().asResponseBody(null, -1L))
                    .build()
            }
            .build()
    }

    @Test
    fun `artifactFileName accepts safe filenames matching per-key extension and falls back on unsafe names`() {
        val validMsi = SelectedDesktopArtifact("windows-msi", artifact("Tubik_0.3.3.msi", "aaaa"))
        assertEquals("Tubik_0.3.3.msi", DesktopUpdateInstaller.artifactFileName(validMsi, "0.3.3"))

        val validTar =
            SelectedDesktopArtifact("linux-tar", artifact("Tubik-linux-x64.tar.gz", "bbbb"))
        assertEquals(
            "Tubik-linux-x64.tar.gz",
            DesktopUpdateInstaller.artifactFileName(validTar, "0.3.3"),
        )

        val unsafeNames =
            listOf(
                "../evil.msi",
                "sub/dir/evil.msi",
                "foo..bar.msi",
                ".hidden.msi",
                ".msi",
                "Tubik.exe",
                "Tubik;calc.msi",
                "Tubik installer.msi",
            )
        for (bad in unsafeNames) {
            val selected = SelectedDesktopArtifact("windows-msi", artifact(bad, "aaaa"))
            assertEquals(
                "Expected fallback for $bad",
                "Tubik-0.3.3-windows-msi.msi",
                DesktopUpdateInstaller.artifactFileName(selected, "0.3.3"),
            )
        }

        val badVersionSelected =
            SelectedDesktopArtifact("linux-deb", artifact("../escape.sh", "cccc"))
        val sanitizedFallback =
            DesktopUpdateInstaller.artifactFileName(badVersionSelected, "../../1.0")
        assertTrue(sanitizedFallback.endsWith("-linux-deb.deb"))
        assertFalse(sanitizedFallback.contains(".."))
        assertFalse(sanitizedFallback.contains('/'))
    }

    @Test
    fun `confineToDir rejects paths escaping or equal to updatesDir`() {
        val base = Paths.get("/tmp/tubik-updates").toAbsolutePath()
        val safe = DesktopUpdateInstaller.confineToDir(base, base.resolve("Tubik.deb"))
        assertEquals(base.resolve("Tubik.deb").normalize(), safe)

        val escaped = runCatching {
            DesktopUpdateInstaller.confineToDir(base, base.resolve("../outside.deb"))
        }
        assertTrue(escaped.exceptionOrNull() is IllegalArgumentException)

        val sameDir = runCatching { DesktopUpdateInstaller.confineToDir(base, base) }
        assertTrue(sameDir.exceptionOrNull() is IllegalArgumentException)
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

    private companion object {
        const val SLOW_CHUNKS = 100
        const val SLOW_CHUNK_BYTES = 8 * 1024
    }
}
