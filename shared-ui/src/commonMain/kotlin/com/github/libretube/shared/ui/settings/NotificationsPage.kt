package com.github.libretube.shared.ui.settings

import com.github.libretube.domain.settings.AppSettings
import com.github.libretube.domain.settings.Dependency
import com.github.libretube.shared.ui.resources.Res
import com.github.libretube.shared.ui.resources.checking_frequency
import com.github.libretube.shared.ui.resources.end_time
import com.github.libretube.shared.ui.resources.notification_time
import com.github.libretube.shared.ui.resources.notification_time_summary
import com.github.libretube.shared.ui.resources.notifications
import com.github.libretube.shared.ui.resources.notify_new_streams
import com.github.libretube.shared.ui.resources.notify_new_streams_summary
import com.github.libretube.shared.ui.resources.required_network
import com.github.libretube.shared.ui.resources.shorts_notifications
import com.github.libretube.shared.ui.resources.start_time
import com.github.libretube.shared.ui.resources.time

internal fun notificationsPage() =
    SettingsPage(
        title = Res.string.notifications,
        sections =
            listOf(
                SettingsSection(Res.string.notifications, notificationsRows1()),
                SettingsSection(Res.string.time, notificationsRows2()),
            ),
    )

private fun notificationsRows1() =
    listOf(
        SwitchRow(
            Res.string.notify_new_streams,
            AppSettings.Notifications,
            summary = Res.string.notify_new_streams_summary,
        ),
        SwitchRow(
            Res.string.shorts_notifications,
            AppSettings.ShortsNotifications,
            dependsOn = Dependency(AppSettings.Notifications),
        ),
        ChoiceRow(
            Res.string.checking_frequency,
            AppSettings.CheckingFrequency,
            CheckingFrequencyOptions,
            dependsOn = Dependency(AppSettings.Notifications),
        ),
        ChoiceRow(
            Res.string.required_network,
            AppSettings.RequiredNetwork,
            RequiredNetworkOptions,
            dependsOn = Dependency(AppSettings.Notifications),
        ),
    )

private fun notificationsRows2() =
    listOf(
        SwitchRow(
            Res.string.notification_time,
            AppSettings.NotificationTime,
            summary = Res.string.notification_time_summary,
        ),
        TimeRow(
            Res.string.start_time,
            AppSettings.NotificationStart,
            dependsOn = Dependency(AppSettings.NotificationTime),
        ),
        TimeRow(
            Res.string.end_time,
            AppSettings.NotificationEnd,
            dependsOn = Dependency(AppSettings.NotificationTime),
        ),
    )
