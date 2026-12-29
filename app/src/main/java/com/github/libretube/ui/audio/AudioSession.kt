package com.github.libretube.ui.audio

import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.github.libretube.domain.PlaybackQueue
import com.github.libretube.player.PlaybackSession
import com.github.libretube.shared.ui.audio.AudioPlayerController
import com.github.libretube.shared.ui.miniplayer.PlayerPosition
import com.github.libretube.ui.models.ChaptersViewModel
import kotlinx.coroutines.launch

/** What is open in the audio player. It outlives the activity when that is recreated. */
class AudioSession : ViewModel() {
    val audio = AudioPlayerController()
    val position = PlayerPosition()

    var isOpen by mutableStateOf(false)
        private set

    var isOffline = false
        private set

    var connection by mutableStateOf<AudioConnection?>(null)
        private set

    private var follower: AudioFollower? = null

    /** Tells apart what was opened one after the other. */
    private var openings = 0

    /** Whether the player can be seen, and so has to be kept up to date. */
    var isActive = false
        set(value) {
            field = value
            follower?.isActive = value
        }

    init {
        viewModelScope.launch {
            PlaybackSession.instance.state.collect {
                audio.update { copy(isMuted = it.isOverloadMuted) }
            }
        }
    }

    fun open(context: Context, chapters: ChaptersViewModel, isOffline: Boolean) {
        close(stopsService = false)
        isOpen = true
        this.isOffline = isOffline
        audio.update { copy(playsNext = PlaybackQueue.instance.isAutoplayOn) }
        val opening = ++openings
        val appContext = context.applicationContext
        connector(appContext, isOffline) { connected ->
            if (opening == openings) {
                connection = connected
                follower =
                    AudioFollower(appContext, connected.player, audio, chapters, viewModelScope)
                        .also { it.isOffline = isOffline }
                        .also { it.isActive = isActive }
                        .also { it.start() }
            } else {
                // what it belonged to was closed before there was a way to tell the service
                if (stopsWhenConnected == opening) connected.stopService()
                connected.release()
            }
        }
    }

    private var stopsWhenConnected = 0

    fun close(stopsService: Boolean) {
        if (!isOpen) return
        isOpen = false
        if (stopsService) stopsWhenConnected = openings
        openings++
        if (stopsService) connection?.stopService()
        release()
        audio.reset()
    }

    private fun release() {
        follower?.stop()
        follower = null
        connection?.release()
        connection = null
    }

    /** What is played goes on without the app. */
    override fun onCleared() {
        openings++
        release()
    }

    companion object {
        /** Replaced in tests, which have no service. */
        internal var connector: AudioConnector = ::connectToService
    }
}
