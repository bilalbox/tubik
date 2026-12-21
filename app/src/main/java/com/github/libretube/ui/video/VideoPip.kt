package com.github.libretube.ui.video

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.Handler
import android.os.Looper
import androidx.activity.trackPipAnimationHintView
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.app.PictureInPictureModeChangedInfo
import androidx.core.content.ContextCompat
import androidx.core.util.Consumer
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import androidx.media3.common.Player
import com.github.libretube.compat.PictureInPictureCompat
import com.github.libretube.compat.PictureInPictureParamsCompat
import com.github.libretube.enums.PlayerEvent
import com.github.libretube.extensions.serializableExtra
import com.github.libretube.helpers.PlayerHelper
import com.github.libretube.helpers.PlayerPipActions
import com.github.libretube.ui.base.BaseActivity
import kotlinx.coroutines.launch

/** What the picture-in-picture window asks of the video player. */
internal interface VideoPipHost {
    val player: Player?

    fun onPictureInPicture(isIn: Boolean)

    fun onNext()

    fun onPrevious()

    fun onBackground()
}

/** Picture-in-picture for as long as a video is open in an activity. */
internal class VideoPip(private val activity: BaseActivity, private val host: VideoPipHost) {
    var isIn by mutableStateOf(PictureInPictureCompat.isInPictureInPictureMode(activity))
        private set

    /** Whether it was asked for with the button, so that the activity isn't really left. */
    private var isEntering = false
    private var isOpen = false

    val isAvailable: Boolean
        get() =
            PictureInPictureCompat.isPictureInPictureAvailable(activity) &&
                PictureInPictureCompat.isPictureInPictureEnabled(activity)

    private val receiver =
        object : BroadcastReceiver() {
            override fun onReceive(context: Context, intent: Intent) {
                val player = host.player
                val event = intent.serializableExtra<PlayerEvent>(PlayerPipActions.CONTROL_TYPE)
                if (player == null || event == null) return
                if (!PlayerHelper.handlePlayerAction(player, event)) run(event)
            }
        }

    private val onChanged =
        Consumer<PictureInPictureModeChangedInfo> {
            isIn = it.isInPictureInPictureMode
            host.onPictureInPicture(isIn)
        }

    private fun run(event: PlayerEvent) {
        when (event) {
            PlayerEvent.Next -> host.onNext()
            PlayerEvent.Prev -> host.onPrevious()
            PlayerEvent.Background -> {
                val wasIn = isIn
                host.onBackground()
                // wait some time in order for the service to get started properly
                val leave = Runnable { if (wasIn) activity.moveTaskToBack(false) }
                Handler(Looper.getMainLooper()).postDelayed(leave, BACKGROUND_DELAY_MILLIS)
            }
            else -> Unit
        }
    }

    fun open(owner: LifecycleOwner, video: android.view.View) {
        isOpen = true
        isIn = PictureInPictureCompat.isInPictureInPictureMode(activity)
        ContextCompat.registerReceiver(
            activity,
            receiver,
            IntentFilter(PlayerPipActions.getIntentActionName(activity)),
            ContextCompat.RECEIVER_NOT_EXPORTED,
        )
        activity.addOnPictureInPictureModeChangedListener(onChanged)
        owner.lifecycleScope.launch {
            owner.repeatOnLifecycle(Lifecycle.State.STARTED) {
                activity.trackPipAnimationHintView(video)
            }
        }
        update()
    }

    /** Without a video, leaving the app mustn't lead to picture-in-picture. */
    fun close() {
        if (!isOpen) return
        isOpen = false
        activity.unregisterReceiver(receiver)
        activity.removeOnPictureInPictureModeChangedListener(onChanged)
        isIn = false
        // the activity may already be destroyed at this point
        val _ = runCatching { update() }
    }

    /** Whether leaving the app leads to picture-in-picture without being asked to. */
    internal val autoEnters: Boolean
        get() = isOpen && host.player?.isPlaying == true

    fun update() = PictureInPictureCompat.setPictureInPictureParams(activity, params)

    fun enter() {
        PictureInPictureCompat.enterPictureInPictureMode(activity, params)
        isEntering = true
    }

    /** The user leaves the app. */
    fun enterIfPlaying() {
        if (isOpen && isAvailable && host.player?.isPlaying == true) {
            PictureInPictureCompat.enterPictureInPictureMode(activity, params)
        }
    }

    /** @return whether the activity is only paused because of picture-in-picture */
    fun wasEntering(): Boolean = isEntering.also { isEntering = false }

    private val params: PictureInPictureParamsCompat
        get() {
            val isPlaying = autoEnters
            return PictureInPictureParamsCompat.Builder()
                .setActions(PlayerPipActions.getPiPModeActions(activity, isPlaying))
                .setAutoEnterEnabled(isPlaying)
                .apply { if (isPlaying) host.player?.let { setAspectRatio(it.videoSize) } }
                .build()
        }

    private companion object {
        const val BACKGROUND_DELAY_MILLIS = 500L
    }
}
