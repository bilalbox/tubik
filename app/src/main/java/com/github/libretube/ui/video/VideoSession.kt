package com.github.libretube.ui.video

import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.ViewModel
import com.github.libretube.api.obj.Streams
import com.github.libretube.extensions.toID
import com.github.libretube.parcelable.PlayerData
import com.github.libretube.shared.ui.miniplayer.PlayerPosition

/** What is open in the video player. It outlives the activity when that is recreated. */
class VideoSession : ViewModel() {
    val position = PlayerPosition()

    /** Tells apart what was opened one after the other, or null if nothing is open. */
    var opened by mutableStateOf<Int?>(null)
        private set

    /** With the video that is played at the moment. */
    var data = PlayerData(null)
        private set

    var isOffline = false
        private set

    var streams: Streams? = null

    var connection: VideoConnection? = null
        private set

    val videoId: String
        get() = data.videoId.orEmpty()

    private var openings = 0
    private var stoppedOpening = 0
    private var connecting = 0

    fun open(data: PlayerData) {
        close(stopsService = true)
        this.data = data.copy(videoId = data.videoId?.toID())
        isOffline = data.isOffline
        streams = null
        opened = ++openings
    }

    fun changeVideo(videoId: String) {
        data = data.copy(videoId = videoId)
    }

    /** @param onConnected isn't called if it was closed in the meantime */
    fun connect(
        context: Context,
        isOffline: Boolean,
        isNoInternet: Boolean,
        starts: Boolean,
        onConnected: () -> Unit,
    ) {
        val opening = opened ?: return
        // it may be asked again, when the user decided whether to play the download
        val attempt = ++connecting
        this.isOffline = isOffline
        val request = VideoRequest(data, isOffline, isNoInternet, starts)
        connector(context.applicationContext, request) { connected ->
            if (opened == opening && connecting == attempt) {
                connection = connected
                onConnected()
            } else {
                // it was closed before there was a way to tell the service
                if (stoppedOpening == opening) connected.stopService()
                connected.release()
            }
        }
    }

    fun close(stopsService: Boolean) {
        val opening = opened ?: return
        opened = null
        if (stopsService) {
            stoppedOpening = opening
            connection?.stopService()
        }
        connection?.release()
        connection = null
    }

    /** The user left the app for good, and there is no picture without it. */
    override fun onCleared() = close(stopsService = true)

    companion object {
        /** Replaced in tests, which have no service. */
        internal var connector: VideoConnector = ::connectToService
    }
}
