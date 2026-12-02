package com.github.libretube.desktop.player

import com.github.libretube.player.NativeMusicRemovalBridge
import java.io.File
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class DesktopDspNativesTest {
    private var savedNativeDir: String? = null
    private var savedResourcesDir: String? = null

    @Before
    fun saveProps() {
        savedNativeDir = System.getProperty(DesktopDspNatives.NATIVE_DIR_PROPERTY)
        savedResourcesDir = System.getProperty("compose.application.resources.dir")
        NativeMusicRemovalBridge.resetLoadStateForTests()
    }

    @After
    fun restoreProps() {
        NativeMusicRemovalBridge.resetLoadStateForTests()
        restore(DesktopDspNatives.NATIVE_DIR_PROPERTY, savedNativeDir)
        restore("compose.application.resources.dir", savedResourcesDir)
    }

    @Test
    fun `resolveNativeDir prefers explicit nativeDir over resources dir`() {
        val preferred =
            File.createTempFile("dsp-pref", ".dir").apply {
                delete()
                mkdirs()
            }
        val resources =
            File.createTempFile("dsp-res", ".dir").apply {
                delete()
                mkdirs()
            }
        val jniName =
            if (System.getProperty("os.name").orEmpty().lowercase().contains("mac")) {
                "libtubik_dsp_jni.dylib"
            } else {
                "libtubik_dsp_jni.so"
            }
        File(preferred, jniName).writeBytes(ByteArray(0))
        File(resources, jniName).writeBytes(ByteArray(0))

        val resolved =
            DesktopDspNatives.resolveNativeDir(
                envNativeDir = preferred.absolutePath,
                resourcesDir = resources.absolutePath,
            )
        assertEquals(preferred.absolutePath, resolved?.absolutePath)
    }

    @Test
    fun `with host library present the engine reports 64 ms latency`() {
        val nativeDir =
            System.getProperty(DesktopDspNatives.NATIVE_DIR_PROPERTY)
                ?: error("test JVM must set tubik.dsp.nativeDir via Gradle")
        assertTrue(DesktopDspNatives.containsJniLibrary(File(nativeDir)))

        System.setProperty(DesktopDspNatives.NATIVE_DIR_PROPERTY, nativeDir)
        NativeMusicRemovalBridge.resetLoadStateForTests()

        val engine = createDesktopMusicRemovalEngine()
        engine.use {
            engine.configure(16_000, 1, 16_000, 1, initialEnabled = true)
            // 1024 samples @ 16 kHz = 64 ms (ADR-0002 / spike 033).
            assertEquals(1024, engine.latencySamples)
        }
    }

    @Test
    fun `without the library createDesktopMusicRemovalEngine fails closed`() {
        val empty =
            File.createTempFile("dsp-empty", ".dir").apply {
                delete()
                mkdirs()
            }
        System.setProperty(DesktopDspNatives.NATIVE_DIR_PROPERTY, empty.absolutePath)
        System.clearProperty("compose.application.resources.dir")
        NativeMusicRemovalBridge.resetLoadStateForTests()

        assertThrows(UnsatisfiedLinkError::class.java) { createDesktopMusicRemovalEngine() }
        assertFalse(NativeMusicRemovalBridge.ensureLoaded())
    }

    private fun restore(key: String, value: String?) {
        if (value == null) System.clearProperty(key) else System.setProperty(key, value)
    }
}
