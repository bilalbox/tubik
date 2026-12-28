package com.github.libretube.desktop

import com.github.libretube.data.settings.InMemorySettingsStore
import java.io.IOException
import java.nio.file.Files
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import okhttp3.Interceptor
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class DesktopUpdateCheckTest {
    @Test
    fun `DesktopVersion matches committed package version shape`() {
        assertTrue(DesktopVersion.NAME.matches(Regex("""\d+\.\d+\.\d+.*""")))
    }

    @Test
    fun `parse fixture desktop-update json`() {
        val manifest =
            DesktopUpdateManifests.parse(
                """
                {
                  "version": "0.2.0",
                  "tag": "desktop-v0.2.0",
                  "downloads": {
                    "linux-deb": {
                      "url": "https://tubik-releases.23p.dev/desktop/tubik_0.2.0_amd64.deb",
                      "sha256": "aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa",
                      "size": 12,
                      "name": "tubik_0.2.0_amd64.deb"
                    }
                  }
                }
                """
                    .trimIndent(),
            )
        assertEquals("0.2.0", manifest.version)
        assertEquals("desktop-v0.2.0", manifest.tag)
        assertEquals(1, manifest.downloads.size)
        assertEquals(
            "tubik_0.2.0_amd64.deb",
            manifest.downloads.getValue("linux-deb").name,
        )
    }

    @Test
    fun `version compare treats patch bumps as newer`() {
        assertTrue(DesktopUpdateManifests.isNewer("0.1.1", "0.1.0"))
        assertTrue(DesktopUpdateManifests.isNewer("0.2.0", "0.1.9"))
        assertFalse(DesktopUpdateManifests.isNewer("0.1.0", "0.1.0"))
        assertFalse(DesktopUpdateManifests.isNewer("0.0.9", "0.1.0"))
        assertEquals(0, DesktopUpdateManifests.compareVersions("1.2.3", "1.2.3"))
    }

    @Test
    fun `evaluate rejects non-allowlisted hosts`() {
        val manifest =
            DesktopUpdateManifest(
                version = "9.0.0",
                tag = "desktop-v9.0.0",
                downloads =
                    mapOf(
                        "linux-deb" to
                            DesktopUpdateArtifact(
                                url = "https://evil.example/tubik.deb",
                                sha256 =
                                    "aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa",
                            ),
                    ),
            )
        val result = DesktopUpdateManifests.evaluate(manifest, "0.1.0")
        assertTrue(result is DesktopUpdateResult.Invalid)
    }

    @Test
    fun `evaluate reports available when remote is newer`() {
        val manifest =
            DesktopUpdateManifest(
                version = "9.0.0",
                tag = "desktop-v9.0.0",
                downloads =
                    mapOf(
                        "linux-deb" to
                            DesktopUpdateArtifact(
                                url =
                                    "https://tubik-releases.23p.dev/desktop/tubik_9.0.0_amd64.deb",
                                sha256 =
                                    "bbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbb",
                            ),
                    ),
            )
        // Fixed baseline so package version bumps do not make remote == current.
        val result = DesktopUpdateManifests.evaluate(manifest, "0.1.0")
        assertTrue(result is DesktopUpdateResult.Available)
    }

    @Test
    fun `sha256File matches known digest`() {
        val path = Files.createTempFile("tubik-update", ".bin")
        Files.write(path, byteArrayOf(1, 2, 3, 4))
        assertEquals(
            "9f64a747e1b97f131fabb6b447296c9b6f0201e79fb3c5356e6c77e89b6a806a",
            DesktopUpdateManifests.sha256File(path),
        )
        Files.deleteIfExists(path)
    }

    @Test
    fun `buildHttpClient disables ssl downgrade redirects and refuses cleartext HTTP`() {
        val client = DesktopUpdateManifests.buildHttpClient()
        assertTrue(client.followRedirects)
        assertFalse(client.followSslRedirects)

        val error = runCatching {
            client
                .newCall(
                    Request.Builder().url("http://tubik-releases.23p.dev/test").build(),
                )
                .execute()
        }
            .exceptionOrNull()
        assertTrue(error is IOException)
        assertTrue(error?.message?.contains("non-HTTPS") == true)
    }

    @Test
    fun `an update found by any check is offered at the next start until it is installed`() =
        runTest(UnconfinedTestDispatcher()) {
            val settings = InMemorySettingsStore()
            val offered = mutableListOf<String>()
            fun checker(version: String) =
                DesktopUpdateChecker(
                    settings = settings,
                    scope = backgroundScope,
                    currentVersion = version,
                    io = UnconfinedTestDispatcher(testScheduler),
                    http = fakeClient(payload = manifestJson("1.1.0").toByteArray()),
                    onAvailable = { offered += it.version },
                )

            checker("1.0.0").fetchAndEvaluate()
            assertEquals(emptyList<String>(), offered)
            checker("1.0.0").start()
            assertEquals(listOf("1.1.0"), offered)
            checker("1.1.0").start()
            assertEquals(listOf("1.1.0"), offered)
        }

    @Test
    fun `fetchAndEvaluate rejects post-redirect disallowed host`() =
        runTest(UnconfinedTestDispatcher()) {
            val redirectedClient =
                OkHttpClient.Builder()
                    .addInterceptor(
                        Interceptor { chain ->
                            val redirectedRequest =
                                chain
                                    .request()
                                    .newBuilder()
                                    .url("https://evil.example/m.json")
                                    .build()
                            Response.Builder()
                                .request(redirectedRequest)
                                .protocol(Protocol.HTTP_1_1)
                                .code(200)
                                .message("OK")
                                .body("{}".toResponseBody("application/json".toMediaType()))
                                .build()
                        },
                    )
                    .build()
            val checker =
                DesktopUpdateChecker(
                    settings = InMemorySettingsStore(),
                    scope = backgroundScope,
                    io = UnconfinedTestDispatcher(testScheduler),
                    http = redirectedClient,
                    onAvailable = {},
                )

            val result = checker.fetchAndEvaluate()
            assertTrue(result is DesktopUpdateResult.Failed)
            assertTrue(
                (result as DesktopUpdateResult.Failed).error.message?.contains("allowlisted") ==
                    true,
            )
        }

    @Test
    fun `fetchAndEvaluate rejects manifest exceeding size cap`() =
        runTest(UnconfinedTestDispatcher()) {
            val oversizedBody = "x".repeat(256)
            val client =
                OkHttpClient.Builder()
                    .addInterceptor(
                        Interceptor { chain ->
                            Response.Builder()
                                .request(chain.request())
                                .protocol(Protocol.HTTP_1_1)
                                .code(200)
                                .message("OK")
                                .body(
                                    oversizedBody.toResponseBody("application/json".toMediaType()),
                                )
                                .build()
                        },
                    )
                    .build()
            val checker =
                DesktopUpdateChecker(
                    settings = InMemorySettingsStore(),
                    scope = backgroundScope,
                    io = UnconfinedTestDispatcher(testScheduler),
                    http = client,
                    maxManifestBytes = 64L,
                    onAvailable = {},
                )

            val result = checker.fetchAndEvaluate()
            assertTrue(result is DesktopUpdateResult.Failed)
            assertTrue(
                (result as DesktopUpdateResult.Failed).error.message?.contains("size limit") ==
                    true,
            )
        }

    @Test
    fun `downloadVerified rejects post-redirect disallowed host`() =
        runTest(UnconfinedTestDispatcher()) {
            val tempDir = Files.createTempDirectory("tubik-update-redirect-test")
            try {
                val artifact = sampleArtifact()
                val target = tempDir.resolve("Tubik.deb")
                val part = tempDir.resolve("Tubik.deb.part")
                val redirectClient =
                    fakeClient(
                        redirectUrl = "https://evil.example/Tubik.deb",
                        payload = ByteArray(4),
                    )
                val checker =
                    DesktopUpdateChecker(
                        settings = InMemorySettingsStore(),
                        scope = backgroundScope,
                        io = UnconfinedTestDispatcher(testScheduler),
                        http = redirectClient,
                        onAvailable = {},
                    )
                val error = checker.downloadVerified(artifact, target)
                assertNotNull(error)
                assertTrue(error!!.contains("allowlisted"))
                assertFalse(Files.exists(part))
                assertFalse(Files.exists(target))
            } finally {
                tempDir.toFile().deleteRecursively()
            }
        }

    @Test
    fun `downloadVerified rejects oversized artifact and cleans up part file`() =
        runTest(UnconfinedTestDispatcher()) {
            val tempDir = Files.createTempDirectory("tubik-update-size-test")
            try {
                val artifact = sampleArtifact()
                val target = tempDir.resolve("Tubik.deb")
                val part = tempDir.resolve("Tubik.deb.part")
                val checker =
                    DesktopUpdateChecker(
                        settings = InMemorySettingsStore(),
                        scope = backgroundScope,
                        io = UnconfinedTestDispatcher(testScheduler),
                        http = fakeClient(payload = ByteArray(128)),
                        maxArtifactBytes = 32L,
                        onAvailable = {},
                    )
                val error = checker.downloadVerified(artifact, target)
                assertNotNull(error)
                assertTrue(error!!.contains("size limit"))
                assertFalse(Files.exists(part))
                assertFalse(Files.exists(target))
            } finally {
                tempDir.toFile().deleteRecursively()
            }
        }

    private fun manifestJson(version: String) =
        """
        {
          "version": "$version",
          "tag": "desktop-v$version",
          "downloads": {
            "windows-msi": {
              "url": "https://tubik-releases.23p.dev/desktop/desktop-v$version/Tubik.msi",
              "sha256": "${"a".repeat(64)}"
            }
          }
        }
        """
            .trimIndent()

    private fun sampleArtifact() =
        DesktopUpdateArtifact(
            url = "https://tubik-releases.23p.dev/desktop/Tubik.deb",
            sha256 = "a".repeat(64),
            size = 10L,
            name = "Tubik.deb",
        )

    private fun fakeClient(redirectUrl: String? = null, payload: ByteArray): OkHttpClient =
        OkHttpClient.Builder()
            .addInterceptor(
                Interceptor { chain ->
                    val req =
                        if (redirectUrl != null) {
                            chain.request().newBuilder().url(redirectUrl).build()
                        } else {
                            chain.request()
                        }
                    Response.Builder()
                        .request(req)
                        .protocol(Protocol.HTTP_1_1)
                        .code(200)
                        .message("OK")
                        .body(payload.toResponseBody("application/octet-stream".toMediaType()))
                        .build()
                },
            )
            .build()
}
