package com.github.libretube.shared.ui.settings

import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.runtime.Composable
import com.github.libretube.constants.PreferenceKeys
import com.github.libretube.shared.ui.resources.Res
import com.github.libretube.shared.ui.resources.allowlist_summary
import com.github.libretube.shared.ui.resources.allowlist_title
import com.github.libretube.shared.ui.resources.app_name
import com.github.libretube.shared.ui.resources.app_updates
import com.github.libretube.shared.ui.resources.app_updates_check_title
import com.github.libretube.shared.ui.resources.appearance
import com.github.libretube.shared.ui.resources.appearance_summary
import com.github.libretube.shared.ui.resources.audio_video
import com.github.libretube.shared.ui.resources.audio_video_summary
import com.github.libretube.shared.ui.resources.auto_update_check_summary
import com.github.libretube.shared.ui.resources.auto_update_check_title
import com.github.libretube.shared.ui.resources.backup_restore
import com.github.libretube.shared.ui.resources.backup_restore_summary
import com.github.libretube.shared.ui.resources.change_parent_pin_summary
import com.github.libretube.shared.ui.resources.change_parent_pin_title
import com.github.libretube.shared.ui.resources.channel_rules
import com.github.libretube.shared.ui.resources.crashlog
import com.github.libretube.shared.ui.resources.general
import com.github.libretube.shared.ui.resources.general_summary
import com.github.libretube.shared.ui.resources.history
import com.github.libretube.shared.ui.resources.history_summary
import com.github.libretube.shared.ui.resources.lock_settings_summary
import com.github.libretube.shared.ui.resources.lock_settings_title
import com.github.libretube.shared.ui.resources.music_removal_summary
import com.github.libretube.shared.ui.resources.music_removal_title
import com.github.libretube.shared.ui.resources.notifications
import com.github.libretube.shared.ui.resources.notify_new_streams
import com.github.libretube.shared.ui.resources.player
import com.github.libretube.shared.ui.resources.player_summary
import com.github.libretube.shared.ui.resources.screen_pin_summary
import com.github.libretube.shared.ui.resources.screen_pin_title
import com.github.libretube.shared.ui.resources.set_parent_pin_summary
import com.github.libretube.shared.ui.resources.set_parent_pin_title
import com.github.libretube.shared.ui.resources.update_notifications_summary
import com.github.libretube.shared.ui.resources.update_notifications_title
import org.jetbrains.compose.resources.StringResource
import org.jetbrains.compose.resources.stringResource

internal val AutoUpdate = BooleanSetting(PreferenceKeys.AUTO_UPDATE_CHECK_ENABLED, true)
internal val UpdateNotifications = BooleanSetting(PreferenceKeys.UPDATE_NOTIFICATIONS_ENABLED, true)

private data class Link(
    val to: SettingsDestination,
    val title: StringResource,
    val summary: StringResource,
)

private val Links =
    listOf(
        Link(SettingsDestination.GENERAL, Res.string.general, Res.string.general_summary),
        Link(SettingsDestination.HISTORY, Res.string.history, Res.string.history_summary),
        Link(SettingsDestination.APPEARANCE, Res.string.appearance, Res.string.appearance_summary),
        Link(SettingsDestination.PLAYER, Res.string.player, Res.string.player_summary),
        Link(
            SettingsDestination.AUDIO_VIDEO,
            Res.string.audio_video,
            Res.string.audio_video_summary,
        ),
        Link(
            SettingsDestination.NOTIFICATIONS,
            Res.string.notifications,
            Res.string.notify_new_streams,
        ),
        Link(
            SettingsDestination.BACKUP,
            Res.string.backup_restore,
            Res.string.backup_restore_summary,
        ),
    )

internal fun LazyListScope.mainPage(
    controllers: SettingsControllers,
    host: SettingsHost,
    onNavigate: (SettingsDestination) -> Unit,
) {
    item("safety") { SectionTitle(stringResource(Res.string.app_name)) }
    safetyRows(controllers.safety, host.supportsScreenPin)
    item("channel-rules") {
        ClickableRow(
            stringResource(Res.string.channel_rules),
            channelRulesSummaryText(controllers.channelRules.summary),
            { onNavigate(SettingsDestination.CHANNEL_RULES) },
        )
    }
    updateRows(controllers, host)
    for (link in Links) {
        item(link.to.name) {
            ClickableRow(
                stringResource(link.title),
                stringResource(link.summary),
                { onNavigate(link.to) },
            )
        }
    }
    if (host.showCrashLog) item("crashlog") { HostRow(Res.string.crashlog, "crashlog", host) }
}

internal fun LazyListScope.safetyAndUpdateRows(
    controllers: SettingsControllers,
    host: SettingsHost,
) {
    item("safety") { SectionTitle(stringResource(Res.string.app_name)) }
    safetyRows(controllers.safety, host.supportsScreenPin)
    updateRows(controllers, host)
    if (host.showCrashLog) item("crashlog") { HostRow(Res.string.crashlog, "crashlog", host) }
}

private fun LazyListScope.updateRows(controllers: SettingsControllers, host: SettingsHost) {
    item("updates") { SectionTitle(stringResource(Res.string.app_updates)) }
    item("auto-update") {
        ToggleRow(
            stringResource(Res.string.auto_update_check_title),
            stringResource(Res.string.auto_update_check_summary),
            controllers.settings.read(AutoUpdate),
            {
                controllers.settings.write(AutoUpdate, it)
                host.onAutoUpdateChange(it)
            },
        )
    }
    item("update-notifications") {
        ToggleRow(
            stringResource(Res.string.update_notifications_title),
            stringResource(Res.string.update_notifications_summary),
            controllers.settings.read(UpdateNotifications),
            { controllers.settings.write(UpdateNotifications, it) },
        )
    }
    item("update") {
        ClickableRow(
            stringResource(Res.string.app_updates_check_title),
            host.updateSummary,
            { host.onAction(SettingsAction("app_update_check")) },
        )
    }
}

@Composable
private fun HostRow(title: StringResource, key: String, host: SettingsHost) {
    ClickableRow(stringResource(title), null, { host.onAction(SettingsAction(key)) })
}

private fun LazyListScope.safetyRows(safety: SafetyController, supportsScreenPin: Boolean) {
    item("allowlist") {
        ToggleRow(
            stringResource(Res.string.allowlist_title),
            stringResource(Res.string.allowlist_summary),
            safety.policy.allowlistEnabled,
            safety::setAllowlist,
        )
    }
    item("music-removal") {
        ToggleRow(
            stringResource(Res.string.music_removal_title),
            stringResource(Res.string.music_removal_summary),
            safety.policy.musicRemovalEnabled,
            safety::setMusicRemoval,
        )
    }
    if (supportsScreenPin) {
        item("screen-pin") {
            ToggleRow(
                stringResource(Res.string.screen_pin_title),
                stringResource(Res.string.screen_pin_summary),
                safety.policy.screenPinEnabled,
                safety::setScreenPin,
            )
        }
    }
    item("lock-settings") {
        ToggleRow(
            stringResource(Res.string.lock_settings_title),
            stringResource(Res.string.lock_settings_summary),
            safety.policy.settingsPinLockEnabled,
            safety::setSettingsLock,
        )
    }
    item("parent-pin") {
        val isSet = safety.policy.isPinSet
        ClickableRow(
            stringResource(
                if (isSet) Res.string.change_parent_pin_title else Res.string.set_parent_pin_title,
            ),
            stringResource(
                if (isSet) Res.string.change_parent_pin_summary
                else Res.string.set_parent_pin_summary,
            ),
            safety::editPin,
        )
    }
}
