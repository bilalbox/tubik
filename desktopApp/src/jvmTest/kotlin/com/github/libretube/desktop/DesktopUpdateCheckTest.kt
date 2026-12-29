package com.github.libretube.desktop

import com.github.libretube.data.settings.InMemorySettingsStore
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

    private fun fakeClient(payload: ByteArray): OkHttpClient =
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
