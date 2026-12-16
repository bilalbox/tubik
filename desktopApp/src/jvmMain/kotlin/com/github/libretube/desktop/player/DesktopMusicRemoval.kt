package com.github.libretube.desktop.player

import com.github.libretube.desktop.DesktopNatives
import com.github.libretube.player.ModelBlobs
import com.github.libretube.player.MusicRemovalProcessorEngine
import com.github.libretube.player.NativeMusicRemovalBridge
import com.github.libretube.player.NativeMusicRemovalEngine
import com.github.libretube.player.SyncTrace
import java.io.File

/**
 * Builds the real Music Removal engine for desktop, or fails closed when the native library is
 * missing (empty Windows package resources, or a broken package).
 */
fun createDesktopMusicRemovalEngine(
    modelBlobsProvider: () -> ModelBlobs = ::defaultDesktopModelBlobs,
): MusicRemovalProcessorEngine {
    DesktopNatives.ensureReady()
    if (!NativeMusicRemovalBridge.ensureLoaded()) {
        throw UnsatisfiedLinkError("tubik_dsp_jni is not available on this platform")
    }
    return NativeMusicRemovalEngine(modelBlobsProvider)
}

private fun defaultDesktopModelBlobs(): ModelBlobs {
    fun load(name: String): ByteArray? =
        sequenceOf(
                {
                    System.getProperty("tubik.models")
                        ?.let { File(it, name) }
                        ?.takeIf { it.isFile }
                        ?.readBytes()
                },
                {
                    System.getProperty("compose.application.resources.dir")
                        ?.takeIf { it.isNotBlank() }
                        ?.let { root ->
                            sequenceOf(File(root, "models/$name"), File(root, name))
                                .firstOrNull { it.isFile }
                                ?.readBytes()
                        }
                },
                {
                    sequenceOf(
                            File("app/src/main/assets/$name"),
                            File("../app/src/main/assets/$name"),
                        )
                        .firstOrNull { it.isFile }
                        ?.readBytes()
                },
                { object {}.javaClass.getResourceAsStream("/models/$name")?.readBytes() },
            )
            .firstNotNullOfOrNull { it() }
    val blobs =
        ModelBlobs(
            primary = load("fastenhancer_s_16k.onnx"),
            fallback = load("fastenhancer_t_16k.onnx"),
            vad = load("silero_vad.onnx"),
        )
    if (blobs.primary == null && blobs.fallback == null) {
        System.err.println(
            "Music Removal models missing (tubik.models / compose resources / app assets)",
        )
    }
    return blobs
}

/**
 * Plan 048 debug diagnostics, off by default: `-Dtubik.syncTrace=true` keeps a bounded sync trace
 * per item and prints it to stderr when the item's pipeline closes. Local only.
 */
internal fun desktopSyncTraceOrNull(): SyncTrace? =
    if (System.getProperty("tubik.syncTrace") == "true") SyncTrace(sink = System.err::println)
    else null
