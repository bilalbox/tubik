package com.github.libretube.ui.audio

import android.content.res.Configuration
import android.os.Bundle
import android.text.format.DateUtils
import androidx.annotation.OptIn
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.unit.Dp
import androidx.lifecycle.DefaultLifecycleObserver
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.ViewModelProvider
import androidx.media3.common.util.UnstableApi
import com.github.libretube.constants.IntentData
import com.github.libretube.extensions.jsonArg
import com.github.libretube.extensions.legacyBundleOf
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
import com.github.libretube.ui.models.ChaptersViewModel
import com.github.libretube.ui.models.CommonPlayerViewModel
import com.github.libretube.ui.sheets.ChaptersBottomSheet
import com.github.libretube.ui.sheets.VideoOptionsBottomSheet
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

    val isOpen
        get() = session.isOpen

    val isOffline
        get() = session.isOffline

    /** Call when the activity is created, after its screens were attached: it is above them. */
    fun attach(saved: Bundle?) {
        back.attach()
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
        session.close(stopsService)
        sizes.isMiniPlayerVisible.value = false
        activity.setPlayerContainerProgress(1f)
    }

    fun play(videoId: String) {
        session.connection?.play(videoId)
    }

    fun switchToVideo(videoId: String) {
        val data = PlayerData(videoId = videoId, isOffline = isOffline)
        session.connection?.enableVideo()
        close(stopsService = false)
        NavigationHelper.openVideoPlayerFragment(activity, data, alreadyStarted = true)
    }

    private val frame =
        object : PlayerFrameHost {
            override fun onMoved(progress: Float) = activity.setPlayerContainerProgress(progress)

            override fun onSettled(isMini: Boolean) {
                sizes.isMiniPlayerVisible.value = isMini
                if (!isMini) activity.clearSearchViewFocus()
            }

            override fun onClosed() = close(stopsService = true)
        }

    /** @param bottom what the mini player must not cover */
    @OptIn(UnstableApi::class)
    @Composable
    fun Content(bottom: Dp) {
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
        AudioPlayerFrame(
            ui,
            session.position,
            frame,
            orientation == Configuration.ORIENTATION_LANDSCAPE,
            bottom,
        )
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
            AudioPlayerDestination.CHAPTERS -> showChapters()
            AudioPlayerDestination.OPTIONS -> showOptions()
        }
    }

    private fun showChapters() {
        val shown = player ?: return
        ChaptersBottomSheet()
            .apply {
                videoSeconds = shown.duration / DateUtils.SECOND_IN_MILLIS
                seekTo = shown::seekTo
            }
            .show(activity.supportFragmentManager)
    }

    private fun showOptions() {
        val current = PlayingQueue.getCurrent() ?: return
        VideoOptionsBottomSheet()
            .apply { arguments = legacyBundleOf(jsonArg(IntentData.streamItem, current)) }
            .show(activity.supportFragmentManager)
    }
}
