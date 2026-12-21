package com.github.libretube.player

import android.content.Context
import android.util.Log

/** Caches bundled Music Removal ONNX model bytes read from APK assets for native `tubik-dsp`. */
object OrtSpeechRuntime {

    private const val TAG = "OrtSpeechRuntime"
    // FastEnhancer Small / Tiny, 16 kHz, trained on DNS-Challenge noise (upstream onnx-dns-v1.0.0)
    const val ASSET_FILENAME = "fastenhancer_s_16k.onnx"
    const val FALLBACK_ASSET_FILENAME = "fastenhancer_t_16k.onnx"
    const val VAD_ASSET_FILENAME = "silero_vad.onnx"

    private class AssetBlobSlot(private val assetFilename: String) {
        @Volatile private var bytes: ByteArray? = null
        private val lock = Any()

        fun getOrLoad(loader: (String) -> ByteArray?): ByteArray? {
            bytes?.let {
                return it
            }
            return synchronized(lock) {
                bytes ?: loader(assetFilename)?.also { bytes = it }
            }
        }

        fun clear() {
            synchronized(lock) { bytes = null }
        }
    }

    private val primarySlot = AssetBlobSlot(ASSET_FILENAME)
    private val fallbackSlot = AssetBlobSlot(FALLBACK_ASSET_FILENAME)
    private val vadSlot = AssetBlobSlot(VAD_ASSET_FILENAME)

    fun warmup(context: Context) {
        NativeMusicRemovalBridge.ensureLoaded()
        loadModelBlobs(context)
    }

    fun loadModelBlobs(
        context: Context,
        reader: (Context, String) -> ByteArray = ::readAssetBytes,
    ): ModelBlobs {
        val appContext = context.applicationContext ?: context
        val loader: (String) -> ByteArray? = { filename ->
            runCatching { reader(appContext, filename) }
                .onFailure { t ->
                    val _ = runCatching { Log.e(TAG, "Unable to read $filename from assets", t) }
                }
                .getOrNull()
        }
        return ModelBlobs(
            primary = primarySlot.getOrLoad(loader),
            fallback = fallbackSlot.getOrLoad(loader),
            vad = vadSlot.getOrLoad(loader),
        )
    }

    internal fun clearSharedInstancesForTests() {
        primarySlot.clear()
        fallbackSlot.clear()
        vadSlot.clear()
    }

    private fun readAssetBytes(context: Context, filename: String): ByteArray =
        context.assets.open(filename).use { it.readBytes() }
}
