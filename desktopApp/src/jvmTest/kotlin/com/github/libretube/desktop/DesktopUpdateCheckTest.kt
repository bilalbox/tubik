package com.github.libretube.desktop

import java.nio.file.Files
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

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
}
