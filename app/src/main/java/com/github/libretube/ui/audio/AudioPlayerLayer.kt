package com.github.libretube.ui.audio

import android.content.res.Configuration
import android.os.Bundle
import androidx.annotation.OptIn
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.unit.Dp
import androidx.lifecycle.DefaultLifecycleObserver
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.ViewModelProvider
import androidx.media3.common.util.UnstableApi
import com.github.libretube.extensions.seekBy
import com.github.libretube.extensions.toID
import com.github.libretube.extensions.togglePlayPauseState
import com.github.libretube.helpers.AudioHelper
import com.github.libretube.helpers.ClipboardHelper
import com.github.libretube.helpers.NavigationHelper
import com.github.libretube.helpers.PlayerHelper
import com.github.libretube.parcelable.PlayerData
import com.github.libretube.shared.ui.audio.AudioPlayerDestination
import com.github.libretube.shared.ui.audio.AudioPlayerHost
import com.github.libretube.shared.ui.audio.AudioPlayerUi
import com.github.libretube.shared.ui.audio.VolumeSwipe
import com.github.libretube.shared.ui.miniplayer.AudioPlayerFrame
import com.github.libretube.shared.ui.miniplayer.PlayerFrameHost
import com.github.libretube.shared.ui.player.PlayerSheet
import com.github.libretube.ui.activities.AbstractPlayerHostActivity
import com.github.libretube.ui.base.ActivityDialog
import com.github.libretube.ui.models.ChaptersViewModel
import com.github.libretube.ui.models.CommonPlayerViewModel
import com.github.libretube.util.PlayingQueue

/** The audio player of an activity, in front of its screens. */
class AudioPlayerLayer(private val activity: AbstractPlayerHostActivity) {
    private val models
        get() = ViewModelProvider(activity)

    internal val session
        get() = models[AudioSession::class.java]

    private val sizes
        get() = models[CommonPlayerViewModel::class.java]

    private val sheets = AudioSheets(activity)
    private val back = AudioBack(activity, this)
    internal val chapters = AudioChapters(activity, this)

    val isOpen
        get() = session.isOpen

    val isOffline
        get() = session.isOffline

    /** Call when the activity is created, after its screens were attached: it is above them. */
    fun attach(saved: Bundle?) {
        back.attach()
        chapters.attach()
        activity.lifecycle.addObserver(
            object : DefaultLifecycleObserver {
                override fun onStart(owner: LifecycleOwner) {
                    session.isActive = true
                }

                override fun onStop(owner: LifecycleOwner) {
                    session.isActive = false
                }

                override fun onDestroy(owner: LifecycleOwner) = sheets.close()
            },
        )
        val wasOpen = saved?.getBoolean(STATE_OPEN) == true
        // otherwise only the activity was recreated
        if (wasOpen && !session.isOpen) {
            open(saved.getBoolean(STATE_OFFLINE), saved.getBoolean(STATE_MINI))
            session.position.place(saved.getBoolean(STATE_MINI))
        }
    }

    fun save() =
        Bundle().apply {
            putBoolean(STATE_OPEN, isOpen)
            putBoolean(STATE_OFFLINE, isOffline)
            putBoolean(STATE_MINI, session.position.isMini)
        }

    fun open(isOffline: Boolean, isMini: Boolean) {
        sheets.close()
        chapters.close()
        session.open(activity, models[ChaptersViewModel::class.java], isOffline)
        if (isMini) session.position.place(mini = true)
        else {
            session.position.place(mini = true)
            session.position.maximize()
        }
    }

    fun close(stopsService: Boolean) {
        if (!isOpen) return
        sheets.close()
        chapters.close()
        session.close(stopsService)
        sizes.isMiniPlayerVisible.value = false
    }

    fun play(videoId: String) {
        session.connection?.play(videoId)
    }

    fun switchToVideo(videoId: String) {
        val data = PlayerData(videoId = videoId, isOffline = isOffline)
        session.connection?.enableVideo()
        close(stopsService = false)
        NavigationHelper.openVideoPlayer(activity, data, alreadyStarted = true)
    }

    private val frame =
        object : PlayerFrameHost {
            override fun onMoved(progress: Float) = Unit

            override fun onSettled(isMini: Boolean) {
                sizes.isMiniPlayerVisible.value = isMini
                if (isMini) chapters.close() else activity.clearSearchViewFocus()
            }

            override fun onClosed() = close(stopsService = true)
        }

    /** @param bottom what the mini player must not cover */
    @OptIn(UnstableApi::class)
    @Composable
    fun Content(bottom: Dp, modifier: Modifier = Modifier) {
        back.Handling()
        if (!isOpen) return
        val ui = remember {
            val device = AudioHelper(activity)
            val volume =
                VolumeSwipe(
                    { PlayerHelper.swipeGestureEnabled },
                    { device.deviceVolume },
                    { device.deviceVolume = it },
                )
            AudioPlayerUi(session.audio, volume, AudioHost(activity, this, sheets))
        }
        val orientation = LocalConfiguration.current.orientation
        val position = session.position
        val isShown by remember(position) { derivedStateOf { position.progress == 0f } }
        Box(modifier.fillMaxSize()) {
            AudioPlayerFrame(
                ui,
                position,
                frame,
                orientation == Configuration.ORIENTATION_LANDSCAPE,
                bottom,
            )
            chapters.Content(isShown, Modifier.align(Alignment.BottomCenter))
        }
    }

    private companion object {
        const val STATE_OPEN = "open"
        const val STATE_OFFLINE = "offline"
        const val STATE_MINI = "mini"
    }
}

private class AudioHost(
    private val activity: AbstractPlayerHostActivity,
    private val layer: AudioPlayerLayer,
    private val sheets: AudioSheets,
) : AudioPlayerHost {
    private val connection
        get() = layer.session.connection

    private val player
        get() = connection?.player

    override fun togglePlaying() {
        player?.togglePlayPauseState()
    }

    override fun seekTo(positionMillis: Long) {
        player?.seekTo(positionMillis)
    }

    override fun seek(forward: Boolean) {
        val increment = PlayerHelper.seekIncrement
        player?.seekBy(if (forward) increment else -increment)
    }

    override fun skip(next: Boolean) {
        val id = if (next) PlayingQueue.getNext() else PlayingQueue.getPrev()
        if (id != null) layer.play(id)
    }

    override fun changePlaysNext(playsNext: Boolean) {
        PlayerHelper.autoPlayEnabled = playsNext
        layer.session.audio.update { copy(playsNext = playsNext) }
    }

    override fun copy(text: String) = ClipboardHelper.save(activity, text = text)

    override fun open(destination: AudioPlayerDestination) {
        when (destination) {
            AudioPlayerDestination.MINI_PLAYER -> layer.session.position.minimize()
            AudioPlayerDestination.CHANNEL ->
                NavigationHelper.navigateChannel(
                    activity,
                    player?.mediaMetadata?.composer?.toString(),
                )
            AudioPlayerDestination.QUEUE -> sheets.open(connection, PlayerSheet.QUEUE)
            AudioPlayerDestination.SPEED -> sheets.open(connection, PlayerSheet.PLAYBACK)
            AudioPlayerDestination.SLEEP_TIMER -> sheets.open(connection, PlayerSheet.SLEEP_TIMER)
            AudioPlayerDestination.VIDEO ->
                PlayingQueue.getCurrent()?.url?.toID()?.let(layer::switchToVideo)
            AudioPlayerDestination.CHAPTERS -> layer.chapters.toggle()
            AudioPlayerDestination.OPTIONS -> showOptions()
        }
    }

    private fun showOptions() {
        val current = PlayingQueue.getCurrent() ?: return
        activity.dialogs.show(ActivityDialog.VideoOptions(current))
    }
}
