package com.github.libretube.helpers

import android.content.Context
import android.net.Uri
import android.util.Log
import com.github.libretube.R
import com.github.libretube.extensions.TAG
import com.github.libretube.extensions.toastFromMainDispatcher
import java.io.IOException
import kotlin.coroutines.cancellation.CancellationException
import kotlinx.serialization.SerializationException

/** Text I/O on documents the user picked, for backups, imports and exports. */
internal object DocumentText {
    /** @throws IOException also when the document can't be opened at all. */
    fun read(context: Context, uri: Uri): String =
        (context.contentResolver.openInputStream(uri) ?: throw IOException("Cannot open $uri"))
            .use { it.bufferedReader().readText() }

    /** @throws IOException also when the document can't be opened at all. */
    fun write(context: Context, uri: Uri, content: String) {
        (context.contentResolver.openOutputStream(uri) ?: throw IOException("Cannot open $uri"))
            .use { it.write(content.encodeToByteArray()) }
    }

    /** Tells the user why [uri] could not be read, understood or written. */
    suspend fun reportFailure(context: Context, uri: Uri, cause: Exception) {
        if (cause is CancellationException) throw cause
        Log.e(TAG(), cause.stackTraceToString())
        val message =
            if (cause is SerializationException) {
                val type = context.contentResolver.getType(uri)
                context.getString(R.string.unsupported_file_format, type)
            } else {
                cause.localizedMessage ?: cause.toString()
            }
        context.toastFromMainDispatcher(message)
    }
}
