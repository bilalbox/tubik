package spike

import com.github.libretube.player.ModelBlobs
import com.github.libretube.player.MusicRemovalProcessorEngine
import com.github.libretube.player.NativeMusicRemovalBridge
import com.github.libretube.player.NativeMusicRemovalEngine
import java.io.File

private fun model(name: String): ByteArray? {
    System.getProperty("tubik.models")?.let { dir ->
        File(dir, name)
            .takeIf { it.exists() }
            ?.let {
                return it.readBytes()
            }
    }
    return object {}.javaClass.getResourceAsStream("/models/$name")?.readBytes()
}

/** The real tubik-dsp engine, or an error when its native library can't load (fail closed). */
fun createEngine(): MusicRemovalProcessorEngine {
    if (!NativeMusicRemovalBridge.ensureLoaded()) {
        throw UnsatisfiedLinkError("tubik_dsp_jni is not available on this platform")
    }
    return NativeMusicRemovalEngine(
        {
            ModelBlobs(
                model("fastenhancer_s_16k.onnx"),
                model("fastenhancer_t_16k.onnx"),
                model("silero_vad.onnx"),
            )
        },
    )
}
