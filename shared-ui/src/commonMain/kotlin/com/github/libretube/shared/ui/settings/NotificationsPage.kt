package com.github.libretube.shared.ui.settings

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
            BooleanSetting("notification_toggle", true),
            summary = Res.string.notify_new_streams_summary,
        ),
        SwitchRow(
            Res.string.shorts_notifications,
            BooleanSetting("shorts_notifications", false),
            dependsOn = Dependency(BooleanSetting("notification_toggle", true)),
        ),
        ChoiceRow(
            Res.string.checking_frequency,
            StringSetting("checking_frequency", "60"),
            CheckingFrequencyOptions,
            dependsOn = Dependency(BooleanSetting("notification_toggle", true)),
        ),
        ChoiceRow(
            Res.string.required_network,
            StringSetting("required_network", "all"),
            RequiredNetworkOptions,
            dependsOn = Dependency(BooleanSetting("notification_toggle", true)),
        ),
    )

private fun notificationsRows2() =
    listOf(
        SwitchRow(
            Res.string.notification_time,
            BooleanSetting("notification_time", false),
            summary = Res.string.notification_time_summary,
        ),
        TimeRow(
            Res.string.start_time,
            StringSetting("notification_start_time", "12:00"),
            dependsOn = Dependency(BooleanSetting("notification_time", false)),
        ),
        TimeRow(
            Res.string.end_time,
            StringSetting("notification_end_time", "12:00"),
            dependsOn = Dependency(BooleanSetting("notification_time", false)),
        ),
    )
