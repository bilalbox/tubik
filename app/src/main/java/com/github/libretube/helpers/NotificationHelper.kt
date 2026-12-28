package com.github.libretube.helpers

import android.content.Context
import androidx.work.Constraints
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.NetworkType
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import com.github.libretube.domain.settings.AppSettings
import com.github.libretube.workers.NotificationWorker
import java.util.concurrent.TimeUnit

object NotificationHelper {
    private const val NOTIFICATION_WORK_NAME = "NotificationService"

    /** Enqueue the work manager task */
    fun enqueueWork(context: Context, existingPeriodicWorkPolicy: ExistingPeriodicWorkPolicy) {
        // get the notification preferences
        PreferenceHelper.initialize(context)
        val notificationsEnabled = AppSettings.Notifications.value

        // schedule the work manager request if logged in and notifications enabled
        if (!notificationsEnabled) {
            // cancel the work if notifications are disabled or the user is not logged in
            WorkManager.getInstance(context).cancelUniqueWork(NOTIFICATION_WORK_NAME)
            return
        }

        val checkingFrequency = AppSettings.CheckingFrequency.value.toLong()

        // required network type for the work
        val networkType =
            when (AppSettings.RequiredNetwork.value) {
                "all" -> NetworkType.CONNECTED
                "wifi" -> NetworkType.UNMETERED
                "metered" -> NetworkType.METERED
                else -> NetworkType.CONNECTED
            }

        // requirements for the work
        // here: network needed to run the task
        val constraints = Constraints.Builder().setRequiredNetworkType(networkType).build()

        // create the worker
        val notificationWorker =
            PeriodicWorkRequestBuilder<NotificationWorker>(
                    checkingFrequency,
                    TimeUnit.MINUTES,
                )
                .setConstraints(constraints)
                .build()

        // enqueue the task to the work manager instance
        WorkManager.getInstance(context)
            .enqueueUniquePeriodicWork(
                NOTIFICATION_WORK_NAME,
                existingPeriodicWorkPolicy,
                notificationWorker,
            )

        // for testing the notifications by the work manager
        /*
        WorkManager.getInstance(context)
            .enqueue(
                OneTimeWorkRequest.Builder(NotificationWorker::class.java)
                    .setConstraints(constraints)
                    .build()
            )
         */
    }
}
