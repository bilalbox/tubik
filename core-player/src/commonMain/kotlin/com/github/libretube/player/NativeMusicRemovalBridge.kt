package com.github.libretube.player

import java.io.File
import java.nio.ByteBuffer

/** JNI symbols bind to this class name; keep the FQCN stable across modules. */
@Suppress("TooManyFunctions") // Flat JNI RegisterNatives surface; do not nest further.
object NativeMusicRemovalBridge {
    private const val LIB_NAME = "tubik_dsp_jni"

    @Volatile private var loadAttempted = false

    @Volatile private var loaded = false

    /** The `tubik.dsp.nativeDir` of the last failed attempt; a new value earns a retry. */
    @Volatile private var attemptedNativeDir: String? = null

    /**
     * Loads the JNI library once. A failure is final only for the native dir it was tried with:
     * desktop sets `tubik.dsp.nativeDir` after startup, so an early caller (the speed clamp in
     * [PlaybackSession]'s init) must not leave Music Removal unloaded for the whole process.
     */
    fun ensureLoaded(): Boolean {
        val nativeDir = System.getProperty("tubik.dsp.nativeDir")?.takeIf { it.isNotBlank() }
        fun shouldTry() = !loaded && !(loadAttempted && nativeDir == attemptedNativeDir)
        if (shouldTry()) {
            synchronized(this) {
                if (shouldTry()) {
                    loadAttempted = true
                    attemptedNativeDir = nativeDir
                    loaded =
                        if (nativeDir != null) {
                            loadFromHostDir(File(nativeDir))
                        } else {
                            runCatching {
                                    System.loadLibrary(LIB_NAME)
                                    true
                                }
                                .getOrDefault(false)
                        }
                }
            }
        }
        return loaded
    }

    /** Clears the sticky load flags so JVM tests can exercise a missing-library path. */
    fun resetLoadStateForTests() {
        synchronized(this) {
            loadAttempted = false
            loaded = false
            attemptedNativeDir = null
        }
    }

    // Host JVM unit tests pass the Gradle-built native directory via tubik.dsp.nativeDir;
    // Android builds always use System.loadLibrary(LIB_NAME).
    @Suppress("UnsafeDynamicallyLoadedCode")
    private fun loadFromHostDir(dir: File): Boolean = runCatching {
        val (ortName, jniName) = hostLibraryNames()
        val ortFile = File(dir, ortName)
        if (ortFile.exists()) {
            loadNativeOnce(ortFile.absolutePath)
        }
        // Windows may also ship onnxruntime_providers_shared.dll beside onnxruntime.dll.
        File(dir, "onnxruntime_providers_shared.dll")
            .takeIf { it.exists() }
            ?.let {
                loadNativeOnce(it.absolutePath)
            }
        loadNativeOnce(File(dir, jniName).absolutePath)
        true
    }
        .getOrDefault(false)

    private fun hostLibraryNames(): Pair<String, String> {
        val os = System.getProperty("os.name").orEmpty().lowercase()
        return when {
            os.contains("win") -> "onnxruntime.dll" to "tubik_dsp_jni.dll"
            os.contains("mac") -> "libonnxruntime.dylib" to "libtubik_dsp_jni.dylib"
            else -> "libonnxruntime.so" to "libtubik_dsp_jni.so"
        }
    }

    private fun loadNativeOnce(absolutePath: String) {
        runCatching { System.load(absolutePath) }
            .recover {
                // Same JVM may re-enter after resetLoadStateForTests(); treat as loaded.
                if (it is UnsatisfiedLinkError && it.message.orEmpty().contains("already loaded")) {
                    Unit
                } else {
                    throw it
                }
            }
            .getOrThrow()
    }

    @JvmStatic
    @Suppress("LongParameterList") // JNI Create matches tubik_dsp_jni.cpp RegisterNatives.
    external fun nativeCreate(
        primaryModel: ByteArray?,
        fallbackModel: ByteArray?,
        vadModel: ByteArray?,
        inputSampleRate: Int,
        inputChannels: Int,
        outputSampleRate: Int,
        outputChannels: Int,
        intraOpThreads: Int,
        enableXnnpack: Boolean,
        enablePostFilter: Boolean,
        requireVadGate: Boolean,
        overloadSustainHops: Int,
        downshiftSustainHops: Int,
        initialEnabled: Boolean,
        initialPlaybackSpeed: Float,
    ): Long

    @JvmStatic
    @Suppress("LongParameterList") // JNI ProcessBuffer matches the C ABI.
    external fun nativeProcessBuffer(
        handle: Long,
        inDirectBuf: ByteBuffer,
        inOffsetBytes: Int,
        inFrames: Int,
        isFloatPcm: Boolean,
        outDirectBuf: ByteBuffer,
        outOffsetBytes: Int,
        outCapacityFrames: Int,
        outStatus: IntArray?,
    ): Int

    @JvmStatic
    @Suppress("LongParameterList") // JNI DrainBuffer matches the C ABI.
    external fun nativeDrainBuffer(
        handle: Long,
        isFloatPcm: Boolean,
        outDirectBuf: ByteBuffer,
        outOffsetBytes: Int,
        outCapacityFrames: Int,
        outStatus: IntArray?,
    ): Int

    @JvmStatic external fun nativeReset(handle: Long)

    @JvmStatic external fun nativeSetEnabled(handle: Long, enabled: Boolean)

    @JvmStatic external fun nativeSetPlaybackSpeed(handle: Long, speed: Float)

    @JvmStatic
    external fun nativeClampPlaybackSpeed(speed: Float, musicRemovalEnabled: Boolean): Float

    @JvmStatic external fun nativeGetStatus(handle: Long, outStatus: IntArray)

    @JvmStatic external fun nativeDestroy(handle: Long)
}
