package com.github.libretube.ui.dialogs

import android.content.Context
import android.net.Uri
import android.widget.Toast
import androidx.annotation.OptIn
import androidx.compose.runtime.mutableStateMapOf
import androidx.core.net.toUri
import androidx.media3.common.util.UnstableApi
import com.github.libretube.db.DatabaseHolder
import com.github.libretube.downloads.nioPath
import com.github.libretube.enums.FileType
import com.github.libretube.extensions.toAndroidUri
import com.github.libretube.util.MediaExporter
import java.io.File
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.launch

/**
 * Downloads that are copied to files the user chose. They go on without the activity, and are
 * forgotten when they fail.
 */
internal object DownloadExports {
    private val scope = CoroutineScope(Dispatchers.IO)

    /** Whether each export that is going on or done is done. */
    val isDone = mutableStateMapOf<String, Boolean>()

    @OptIn(UnstableApi::class)
    fun start(context: Context, videoId: String, output: Uri) {
        val appContext = context.applicationContext
        isDone[videoId] = false
        fun failed(message: String?) =
            MainScope().launch {
                isDone.remove(videoId)
                message?.let { Toast.makeText(appContext, it, Toast.LENGTH_SHORT).show() }
            }
        val done: () -> Unit = { MainScope().launch { isDone[videoId] = true } }
        scope.launch {
            runCatching {
                val items =
                    DatabaseHolder.Database.downloadDao().getDownloadById(videoId)?.downloadItems
                val video = items?.firstOrNull { it.type == FileType.VIDEO }?.nioPath
                val audio = items?.firstOrNull { it.type == FileType.AUDIO }?.nioPath
                when {
                    audio != null && video != null ->
                        mux(
                            appContext,
                            audio.toAndroidUri(),
                            video.toAndroidUri(),
                            output,
                            done,
                            ::failed,
                        )
                    video != null || audio != null -> {
                        val file = (video ?: audio)!!.toAndroidUri()
                        MediaExporter.copyFileContents(appContext, file, output)
                        done()
                    }
                    else -> failed(null)
                }
            }
                .onFailure { failed(it.message.orEmpty()) }
        }
    }

    @OptIn(UnstableApi::class)
    private fun mux(
        context: Context,
        audio: Uri,
        video: Uri,
        output: Uri,
        onDone: () -> Unit,
        onFailed: (String) -> Unit,
    ) {
        // opened right away, as the URI becomes invalid some time after the file was chosen
        val stream = context.contentResolver.openOutputStream(output)!!
        // the exporter can only write to paths
        val temporary = File.createTempFile("mux", ".mp4", context.cacheDir)
        MediaExporter.muxMedia(
            context,
            audio,
            video,
            temporary.path,
            onCompletion = {
                MediaExporter.copyFileContents(
                    context.contentResolver.openInputStream(temporary.toUri())!!,
                    stream,
                )
                temporary.delete()
                onDone()
            },
            onError = { error ->
                error.printStackTrace()
                onFailed(error.message.orEmpty())
            },
        )
    }
}
