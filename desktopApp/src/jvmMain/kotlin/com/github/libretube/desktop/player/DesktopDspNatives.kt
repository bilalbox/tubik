package com.github.libretube.desktop.player

import java.io.File

/**
 * Resolves and installs the absolute path to `tubik_dsp_jni` (+ ORT) before
 * [com.github.libretube.player.NativeMusicRemovalBridge] is touched.
 *
 * Packaged apps use `compose.application.resources.dir` (synced from `:app:buildHostTubikDspJni`).
 * Dev/tests can set `tubik.dsp.nativeDir` directly. Windows has no host library until plan 036 —
 * then Music Removal fails closed.
 */
object DesktopDspNatives {
    const val NATIVE_DIR_PROPERTY = "tubik.dsp.nativeDir"
    private const val RESOURCES_DIR_PROPERTY = "compose.application.resources.dir"

    /** Sets [NATIVE_DIR_PROPERTY] when a directory with the JNI library is found. */
    fun installBeforeBridge() {
        if (!System.getProperty(NATIVE_DIR_PROPERTY).isNullOrBlank()) return
        resolveNativeDir()?.let { System.setProperty(NATIVE_DIR_PROPERTY, it.absolutePath) }
    }

    fun resolveNativeDir(
        envNativeDir: String? = System.getProperty(NATIVE_DIR_PROPERTY),
        resourcesDir: String? = System.getProperty(RESOURCES_DIR_PROPERTY),
    ): File? {
        val fromEnv =
            envNativeDir
                ?.takeIf { it.isNotBlank() }
                ?.let { File(it) }
                ?.takeIf { containsJniLibrary(it) }
        val fromResources =
            resourcesDir
                ?.takeIf { it.isNotBlank() }
                ?.let { File(it) }
                ?.takeIf { containsJniLibrary(it) }
        return fromEnv ?: fromResources
    }

    fun containsJniLibrary(dir: File): Boolean {
        if (!dir.isDirectory) return false
        val isMac = System.getProperty("os.name").orEmpty().lowercase().contains("mac")
        val jniName = if (isMac) "libtubik_dsp_jni.dylib" else "libtubik_dsp_jni.so"
        return File(dir, jniName).isFile
    }
}
