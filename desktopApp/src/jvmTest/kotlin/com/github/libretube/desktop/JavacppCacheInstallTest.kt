package com.github.libretube.desktop

import java.io.File
import java.nio.file.Files
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class JavacppCacheInstallTest {
    private val root = Files.createTempDirectory("tubik-javacpp-cache-test").toFile()
    private var savedCachedir: String? = null

    @Before
    fun saveProp() {
        savedCachedir = System.getProperty("org.bytedeco.javacpp.cachedir")
        System.clearProperty("org.bytedeco.javacpp.cachedir")
    }

    @After
    fun restoreProp() {
        if (savedCachedir == null) {
            System.clearProperty("org.bytedeco.javacpp.cachedir")
        } else {
            System.setProperty("org.bytedeco.javacpp.cachedir", savedCachedir)
        }
        root.deleteRecursively()
    }

    @Test
    fun usesPackagedCacheWhenWritable() {
        val packaged = File(root, "packaged").also { it.mkdirs() }
        File(packaged, "native.bin").writeText("ffmpeg")
        val user = File(root, "user-cache").also { it.mkdirs() }
        installJavacppCacheFromResources(packagedCache = packaged, userCache = user)
        assertEquals(packaged.absolutePath, System.getProperty("org.bytedeco.javacpp.cachedir"))
        assertTrue(user.list().isNullOrEmpty())
    }

    @Test
    fun seedsUserCacheWhenPackagedNotWritable() {
        val packaged = File(root, "packaged").also { it.mkdirs() }
        File(packaged, "subdir").mkdirs()
        File(packaged, "subdir/native.bin").writeText("ffmpeg")
        packaged.setReadOnlyRecursive()
        val user = File(root, "user-cache")
        assertFalse(isDirectoryWritable(packaged))
        installJavacppCacheFromResources(packagedCache = packaged, userCache = user)
        assertEquals(user.absolutePath, System.getProperty("org.bytedeco.javacpp.cachedir"))
        assertEquals("ffmpeg", File(user, "subdir/native.bin").readText())
    }

    @Test
    fun leavesExistingSystemPropertyAlone() {
        System.setProperty("org.bytedeco.javacpp.cachedir", "/already/set")
        val packaged = File(root, "packaged").also { it.mkdirs() }
        installJavacppCacheFromResources(
            packagedCache = packaged,
            userCache = File(root, "u").also { it.mkdirs() },
        )
        assertEquals("/already/set", System.getProperty("org.bytedeco.javacpp.cachedir"))
    }
}

private fun File.setReadOnlyRecursive() {
    walkBottomUp().forEach { it.setWritable(false) }
    setWritable(false)
}
