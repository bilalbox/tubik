package com.github.libretube.ui.dialogs

import android.content.ClipData
import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.core.content.FileProvider
import com.github.libretube.BuildConfig
import com.github.libretube.R
import com.github.libretube.helpers.ImageHelper
import com.github.libretube.helpers.IntentHelper
import com.github.libretube.repo.UserDataRepository
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** Links leave the app only through [IntentHelper], which asks for the Parent PIN. */
internal object Sharing {
    fun copy(context: Context, link: String) = IntentHelper.copyLink(context, link)

    /** @param preview of what is shared, which is sent along if it can be downloaded */
    fun send(context: Context, link: String, title: String?, preview: String?) {
        val intent =
            Intent(Intent.ACTION_SEND)
                .putExtra(Intent.EXTRA_TEXT, link)
                .putExtra(Intent.EXTRA_TITLE, title)
                .setType("text/plain")
        IntentHelper.share(context, intent, context.getString(R.string.shareTo)) {
            val uri = preview?.let { previewUri(context.applicationContext, it) }
            if (uri != null) {
                it.clipData = ClipData.newRawUri(null, uri)
                it.data = uri
                it.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
        }
    }

    /** Where the video was left in the watch history. */
    suspend fun watchedSeconds(videoId: String): Long? =
        withContext(Dispatchers.IO) {
            runCatching {
                UserDataRepository.instance
                    .getFromWatchHistory(videoId)
                    ?.metadata
                    ?.positionMillis
                    ?.let(::seconds)
            }
                .getOrNull()
        }

    private suspend fun previewUri(context: Context, url: String): Uri? {
        val file =
            withContext(Dispatchers.IO) {
                val directory = File(context.cacheDir, "share_image").also { it.mkdirs() }
                val file = File(directory, "share_preview.png")
                file.takeIf { ImageHelper.downloadImage(context, url, file.toPath()) }
            } ?: return null
        return FileProvider.getUriForFile(
            context,
            "${BuildConfig.APPLICATION_ID}.fileprovider",
            file,
        )
    }

    /** The whole seconds of [millis], which a link starts at. */
    internal fun seconds(millis: Long): Long = millis / MILLIS_PER_SECOND

    private const val MILLIS_PER_SECOND = 1000L
}
