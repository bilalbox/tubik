package com.github.libretube.services

import android.app.NotificationManager
import android.app.PendingIntent.FLAG_CANCEL_CURRENT
import android.app.PendingIntent.FLAG_UPDATE_CURRENT
import android.content.Context
import android.content.Intent
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationCompat.Builder
import androidx.core.app.PendingIntentCompat
import com.github.libretube.LibreTubeApp.Companion.DOWNLOAD_CHANNEL_NAME
import com.github.libretube.R
import com.github.libretube.constants.IntentData
import com.github.libretube.db.obj.DownloadItem
import com.github.libretube.extensions.formatAsFileSize
import com.github.libretube.helpers.DownloadHelper.getNotificationId
import com.github.libretube.receivers.NotificationReceiver
import com.github.libretube.receivers.NotificationReceiver.Companion.ACTION_DOWNLOAD_PAUSE
import com.github.libretube.receivers.NotificationReceiver.Companion.ACTION_DOWNLOAD_RESUME
import com.github.libretube.receivers.NotificationReceiver.Companion.ACTION_DOWNLOAD_STOP
import com.github.libretube.ui.activities.MainActivity

/**
 * Renders the per-item download notifications. Extracted from `DownloadService` so the service can
 * stay a thin host around [com.github.libretube.downloads.DownloadEngine].
 */
class DownloadNotificationManager(
    private val context: Context,
    private val notificationManager: NotificationManager,
) {
    /** Active per-item notification builders, keyed by download item id. */
    private val builders = mutableMapOf<Int, Builder>()

    fun onRunning(item: DownloadItem) {
        val notificationBuilder = getNotificationBuilder(item)
        builders[item.id] = notificationBuilder
        setResumeNotification(notificationBuilder, item)
    }

    fun onProgress(item: DownloadItem, totalRead: Long) {
        val notificationBuilder = builders[item.id] ?: return
        updateNotification(notificationBuilder, item, totalRead.toInt())
    }

    fun onCompleted(item: DownloadItem) {
        val notificationBuilder = builders.remove(item.id) ?: getNotificationBuilder(item)
        setPauseNotification(notificationBuilder, item, isCompleted = true)
    }

    fun onPaused(item: DownloadItem) {
        val notificationBuilder = builders.remove(item.id) ?: getNotificationBuilder(item)
        setPauseNotification(notificationBuilder, item, isCompleted = false)
    }

    fun onFailed(item: DownloadItem) {
        val notificationBuilder = builders.remove(item.id) ?: getNotificationBuilder(item)
        setPauseNotification(notificationBuilder, item, isCompleted = false)
    }

    fun onStopped(item: DownloadItem) {
        builders.remove(item.id)
        notificationManager.cancel(item.getNotificationId())
    }

    private fun updateNotification(
        notificationBuilder: Builder,
        item: DownloadItem,
        totalRead: Int,
    ) {
        notificationBuilder
            .setContentText(
                totalRead.formatAsFileSize() + " / " + item.downloadSize.formatAsFileSize(),
            )
            .setProgress(item.downloadSize.toInt(), totalRead, false)
        notificationManager.notify(item.getNotificationId(), notificationBuilder.build())
    }

    private fun getNotificationBuilder(item: DownloadItem): Builder {
        val intent =
            Intent(context, MainActivity::class.java).putExtra(IntentData.OPEN_DOWNLOADS, true)
        val activityIntent =
            PendingIntentCompat.getActivity(context, 0, intent, FLAG_CANCEL_CURRENT, false)

        return Builder(context, DOWNLOAD_CHANNEL_NAME)
            .setContentTitle("[${item.type}] ${item.fileName}")
            .setProgress(0, 0, true)
            .setOngoing(true)
            .setContentIntent(activityIntent)
            .setForegroundServiceBehavior(NotificationCompat.FOREGROUND_SERVICE_IMMEDIATE)
            .setGroupAlertBehavior(NotificationCompat.GROUP_ALERT_SUMMARY)
            .setGroup(DOWNLOAD_NOTIFICATION_GROUP)
    }

    private fun setResumeNotification(notificationBuilder: Builder, item: DownloadItem) {
        notificationBuilder
            .setSmallIcon(android.R.drawable.stat_sys_download)
            .setWhen(System.currentTimeMillis())
            .setOngoing(true)
            .clearActions()
            .addAction(action(R.drawable.ic_pause, R.string.pause, ACTION_DOWNLOAD_PAUSE, item.id))
            .addAction(
                // the stop request code must differ from the pause/resume action's
                action(
                    R.drawable.ic_stop,
                    R.string.stop,
                    ACTION_DOWNLOAD_STOP,
                    item.id,
                    Int.MAX_VALUE / 2 - item.id,
                ),
            )

        notificationManager.notify(item.getNotificationId(), notificationBuilder.build())
    }

    private fun setPauseNotification(
        notificationBuilder: Builder,
        item: DownloadItem,
        isCompleted: Boolean = false,
    ) {
        notificationBuilder.setProgress(0, 0, false).setOngoing(false).clearActions()

        if (isCompleted) {
            notificationBuilder
                .setSmallIcon(R.drawable.ic_done)
                .setContentText(context.getString(R.string.download_completed))
        } else {
            notificationBuilder
                .setSmallIcon(R.drawable.ic_pause)
                .setContentText(context.getString(R.string.download_paused))
                .addAction(
                    action(R.drawable.ic_play, R.string.resume, ACTION_DOWNLOAD_RESUME, item.id),
                )
                .addAction(
                    // the stop request code must differ from the pause/resume action's
                    action(
                        R.drawable.ic_stop,
                        R.string.stop,
                        ACTION_DOWNLOAD_STOP,
                        item.id,
                        Int.MAX_VALUE / 2 - item.id,
                    ),
                )
        }
        notificationManager.notify(item.getNotificationId(), notificationBuilder.build())
    }

    private fun action(
        iconRes: Int,
        labelRes: Int,
        intentAction: String,
        id: Int,
        requestCode: Int = id,
    ): NotificationCompat.Action {
        val intent =
            Intent(context, NotificationReceiver::class.java)
                .setAction(intentAction)
                .putExtra("id", id)

        return NotificationCompat.Action.Builder(
                iconRes,
                context.getString(labelRes),
                PendingIntentCompat.getBroadcast(
                    context,
                    requestCode,
                    intent,
                    FLAG_UPDATE_CURRENT,
                    false,
                ),
            )
            .build()
    }

    companion object {
        const val DOWNLOAD_NOTIFICATION_GROUP = "download_notification_group"
    }
}
