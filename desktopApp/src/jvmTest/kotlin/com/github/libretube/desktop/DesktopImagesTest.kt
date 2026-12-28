package com.github.libretube.desktop

import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class DesktopImagesTest {
    @Test
    fun fetchesDecodesAndCachesAnImage() {
        val cacheDir = Files.createTempDirectory("tubik-images")
        try {
            assertEquals(0, checkImage(cacheDir))
            assertTrue(Files.isDirectory(cacheDir.resolve("images")))
        } finally {
            cacheDir.toFile().deleteRecursively()
        }
    }
}
