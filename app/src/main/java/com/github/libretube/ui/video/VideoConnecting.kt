package com.github.libretube.ui.video

import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.withStarted
import com.github.libretube.db.DatabaseHolder
import com.github.libretube.db.obj.DownloadWithItems
import com.github.libretube.downloads.isReadyOnDisk
import com.github.libretube.ui.activities.NoInternetActivity
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Connects what is opened in [layer] to the service. */
internal class VideoConnecting(private val layer: VideoPlayerLayer) {
    private val session
        get() = layer.session

    /** Plays the ready on-disk download when available, otherwise streams online. */
    fun connectPreferringDownload() {
        val owner = layer.screen?.owner ?: return
        owner.lifecycleScope.launch {
            val id = session.videoId
            val isReady =
                withContext(Dispatchers.IO) {
                    // the video can be played without knowing that
                    runCatching { findDownload(id)?.isReadyOnDisk() == true }.getOrDefault(false)
                }
            owner.withStarted { connect(starts = true, isOffline = isReady) }
        }
    }

    /** Checks whether [videoId] has a ready on-disk download before switching players. */
    fun resolveDownload(videoId: String, onResolved: (isOffline: Boolean) -> Unit) {
        val owner = layer.screen?.owner ?: return onResolved(false)
        owner.lifecycleScope.launch {
            val isReady =
                withContext(Dispatchers.IO) {
                    // the video can be streamed without knowing that
                    runCatching { findDownload(videoId)?.isReadyOnDisk() == true }
                        .getOrDefault(false)
                }
            owner.withStarted { onResolved(isReady) }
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

    companion object {
        /** The download of a video, if there is one. Tests replace it. */
        internal var findDownload: suspend (videoId: String) -> DownloadWithItems? = {
            DatabaseHolder.Database.downloadDao().findById(it)
        }
    }
}
