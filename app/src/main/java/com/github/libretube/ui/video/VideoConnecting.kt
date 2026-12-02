package com.github.libretube.ui.video

import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.withStarted
import com.github.libretube.db.DatabaseHolder
import com.github.libretube.db.obj.DownloadWithItems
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
                    runCatching { findDownload(id) }.getOrNull()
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

    /**
     * While a download is played, the user is asked first whether to play the download of
     * [videoId], which the running service then plays: starting the offline service again right
     * after stopping it leaves the video without a picture.
     *
     * @param onStreamed it isn't downloaded, or the user wants to stream it
     */
    fun switchToDownload(videoId: String, onDownload: () -> Unit, onStreamed: () -> Unit) {
        val owner = layer.screen?.owner ?: return onStreamed()
        owner.lifecycleScope.launch {
            val download =
                withContext(Dispatchers.IO) {
                    // the video can be streamed without knowing that
                    runCatching { findDownload(videoId) }.getOrNull()
                } ?: return@launch onStreamed()
            owner.withStarted {
                askToPlayOffline(layer.activity, owner, download) { isOffline ->
                    if (isOffline) onDownload() else onStreamed()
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

    companion object {
        /** The download of a video, if there is one. Tests replace it. */
        internal var findDownload: suspend (videoId: String) -> DownloadWithItems? = {
            DatabaseHolder.Database.downloadDao().findById(it)
        }
    }
}
