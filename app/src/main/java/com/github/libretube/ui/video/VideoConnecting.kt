package com.github.libretube.ui.video

import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.withStarted
import com.github.libretube.db.DatabaseHolder
import com.github.libretube.ui.activities.NoInternetActivity
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Connects what is opened in [layer] to the service. */
internal class VideoConnecting(private val layer: VideoPlayerLayer) {
    private val session
        get() = layer.session

    /** The user is asked first if the video was downloaded. */
    fun connectUnlessDownloaded() {
        val owner = layer.screen?.owner ?: return
        owner.lifecycleScope.launch {
            val id = session.videoId
            val download =
                withContext(Dispatchers.IO) {
                    // the video can be played without knowing that
                    runCatching { DatabaseHolder.Database.downloadDao().findById(id) }.getOrNull()
                }
            if (download == null) {
                connect(starts = true)
            } else {
                owner.withStarted {
                    askToPlayOffline(layer.activity, owner, download) { isOffline ->
                        connect(starts = true, isOffline = isOffline)
                    }
                }
            }
        }
    }

    /** @param starts whether the video is played from the start */
    fun connect(starts: Boolean, isOffline: Boolean = session.isOffline) {
        val isNoInternet = layer.activity is NoInternetActivity
        session.connect(layer.activity, isOffline, isNoInternet, starts) {
            // the activity may have been recreated, and this is then about the new screen
            layer.screen?.connect()
            if (!starts) layer.screen?.resume()
        }
    }
}
