package com.github.libretube.helpers

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.content.res.Resources
import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import androidx.core.app.PendingIntentCompat
import androidx.core.app.RemoteActionCompat
import androidx.core.content.res.ResourcesCompat
import androidx.core.graphics.drawable.IconCompat
import androidx.core.graphics.drawable.toBitmap
import com.github.libretube.R
import com.github.libretube.domain.settings.AppSettings
import com.github.libretube.enums.PlayerEvent
import kotlin.time.Duration.Companion.milliseconds

/** The actions offered in the picture-in-picture window, and their broadcasts. */
object PlayerPipActions {
    private const val ACTION_MEDIA_CONTROL = "media_control"
    private const val SEEK_TEXT_SIZE_DP = 15
    private const val SEEK_TEXT_X = 0.5f
    private const val SEEK_TEXT_Y = 0.65f
    const val CONTROL_TYPE = "control_type"

    fun getIntentActionName(context: Context): String {
        return context.packageName + "." + ACTION_MEDIA_CONTROL
    }

    private fun getRemoteAction(
        activity: Activity,
        icon: IconCompat,
        @StringRes title: Int,
        event: PlayerEvent,
    ): RemoteActionCompat {
        val intent =
            Intent(getIntentActionName(activity))
                .setPackage(activity.packageName)
                .putExtra(CONTROL_TYPE, event)
        val pendingIntent =
            PendingIntentCompat.getBroadcast(activity, event.ordinal, intent, 0, false)!!

        val text = activity.getString(title)
        return RemoteActionCompat(icon, text, text, pendingIntent)
    }

    private fun seekIconWithSpeed(resources: Resources, @DrawableRes resourceId: Int): IconCompat {
        val textSize = SEEK_TEXT_SIZE_DP * resources.displayMetrics.density
        val bitmap = ResourcesCompat.getDrawable(resources, resourceId, null)!!.toBitmap()
        ImageHelper.insertText(
            bitmap,
            seekStepMillis.milliseconds.inWholeSeconds.toString(),
            SEEK_TEXT_X,
            SEEK_TEXT_Y,
            textSize,
        )
        return IconCompat.createWithBitmap(bitmap)
    }

    /** Create controls to use in the PiP window */
    fun getPiPModeActions(activity: Activity, isPlaying: Boolean): List<RemoteActionCompat> {
        val audioModeAction =
            getRemoteAction(
                activity,
                IconCompat.createWithResource(activity, R.drawable.ic_headphones),
                R.string.background_mode,
                PlayerEvent.Background,
            )

        val rewindAction =
            getRemoteAction(
                activity,
                seekIconWithSpeed(activity.resources, R.drawable.ic_rewind),
                R.string.rewind,
                PlayerEvent.Rewind,
            )

        val playPauseAction =
            getRemoteAction(
                activity,
                IconCompat.createWithResource(
                    activity,
                    if (isPlaying) R.drawable.ic_pause else R.drawable.ic_play,
                ),
                if (isPlaying) R.string.resume else R.string.pause,
                PlayerEvent.PlayPause,
            )

        val skipNextAction =
            getRemoteAction(
                activity,
                IconCompat.createWithResource(activity, R.drawable.ic_next),
                R.string.play_next,
                PlayerEvent.Next,
            )

        val forwardAction =
            getRemoteAction(
                activity,
                seekIconWithSpeed(activity.resources, R.drawable.ic_forward),
                R.string.forward,
                PlayerEvent.Forward,
            )
        return if (AppSettings.AlternativePipControls.value) {
            listOf(audioModeAction, playPauseAction, skipNextAction)
        } else {
            listOf(rewindAction, playPauseAction, forwardAction)
        }
    }
}
