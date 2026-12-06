package com.github.libretube.helpers

import android.content.ClipData
import android.content.Context
import android.content.Intent
import androidx.core.content.FileProvider
import com.github.libretube.BuildConfig
import com.github.libretube.R
import com.github.libretube.util.AccessControl
import com.github.libretube.util.PinPromptAdapter
import java.io.File
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Dispatches transcript text to Android's share sheet via [IntentHelper.share] (which enforces the
 * Parent PIN while the Allowlist is on), falling back to a temporary `.txt` file via [FileProvider]
 * when the UTF-8 payload exceeds [INLINE_MAX_BYTES].
 */
object TranscriptSharer {
    const val INLINE_MAX_BYTES = 500 * 1024
    private const val SHARE_DIR = "share_transcript"
    private const val MAX_FILE_BASE_LENGTH = 64
    private val UnsafeFileChars = Regex("""[^A-Za-z0-9._ -]+""")

    @Suppress("LongParameterList") // Allows testing with injected threshold, dispatcher, and PIN.
    fun share(
        context: Context,
        title: String,
        text: String,
        accessControl: AccessControl = AccessControl.instance,
        prompt: PinPromptAdapter? = null,
        inlineMaxBytes: Int = INLINE_MAX_BYTES,
        io: CoroutineDispatcher = Dispatchers.IO,
    ) {
        val utf8Bytes = text.toByteArray(Charsets.UTF_8)
        val subject = title.takeIf { it.isNotBlank() } ?: context.getString(R.string.captions)
        val chooserTitle = context.getString(R.string.shareTo)
        val intent =
            Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_SUBJECT, subject)

        val prepare: suspend (Intent) -> Unit =
            if (utf8Bytes.size <= inlineMaxBytes) {
                { sendIntent -> sendIntent.putExtra(Intent.EXTRA_TEXT, text) }
            } else {
                { sendIntent ->
                    val appContext = context.applicationContext
                    val file =
                        withContext(io) {
                            val dir = File(appContext.cacheDir, SHARE_DIR).apply { mkdirs() }
                            dir.listFiles()?.forEach { stale ->
                                if (stale.isFile && stale.extension == "txt") stale.delete()
                            }
                            val target = File(dir, "${sanitizeFileName(subject)}.txt")
                            target.writeBytes(utf8Bytes)
                            target
                        }
                    val uri =
                        FileProvider.getUriForFile(
                            appContext,
                            "${BuildConfig.APPLICATION_ID}.fileprovider",
                            file,
                        )
                    sendIntent.putExtra(Intent.EXTRA_STREAM, uri)
                    sendIntent.clipData = ClipData.newRawUri(null, uri)
                    sendIntent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                }
            }

        if (prompt != null) {
            IntentHelper.share(context, intent, chooserTitle, accessControl, prompt, prepare)
        } else {
            IntentHelper.share(context, intent, chooserTitle, accessControl, prepare = prepare)
        }
    }

    internal fun sanitizeFileName(raw: String): String {
        val cleaned = UnsafeFileChars.replace(raw.trim(), "_").trim('.', '_', ' ')
        return cleaned.take(MAX_FILE_BASE_LENGTH).ifBlank { "transcript" }
    }
}
