package com.github.libretube.shared.ui.settings

import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.runtime.Composable
import com.github.libretube.domain.settings.AppSettings
import com.github.libretube.shared.ui.resources.Res
import com.github.libretube.shared.ui.resources.allowlist_summary
import com.github.libretube.shared.ui.resources.allowlist_title
import com.github.libretube.shared.ui.resources.app_updates_check_title
import com.github.libretube.shared.ui.resources.appearance_summary
import com.github.libretube.shared.ui.resources.audio_video_summary
import com.github.libretube.shared.ui.resources.auto_update_check_summary
import com.github.libretube.shared.ui.resources.auto_update_check_title
import com.github.libretube.shared.ui.resources.backup_restore_summary
import com.github.libretube.shared.ui.resources.change_parent_pin_summary
import com.github.libretube.shared.ui.resources.change_parent_pin_title
import com.github.libretube.shared.ui.resources.channel_rules
import com.github.libretube.shared.ui.resources.crashlog
import com.github.libretube.shared.ui.resources.general_summary
import com.github.libretube.shared.ui.resources.history_summary
import com.github.libretube.shared.ui.resources.lock_settings_summary
import com.github.libretube.shared.ui.resources.lock_settings_title
import com.github.libretube.shared.ui.resources.music_removal_summary
import com.github.libretube.shared.ui.resources.music_removal_title
import com.github.libretube.shared.ui.resources.notify_new_streams
import com.github.libretube.shared.ui.resources.player_summary
import com.github.libretube.shared.ui.resources.safety_summary_off
import com.github.libretube.shared.ui.resources.safety_summary_on
import com.github.libretube.shared.ui.resources.screen_pin_summary
import com.github.libretube.shared.ui.resources.screen_pin_title
import com.github.libretube.shared.ui.resources.set_parent_pin_summary
import com.github.libretube.shared.ui.resources.set_parent_pin_title
import com.github.libretube.shared.ui.resources.update_notifications_summary
import com.github.libretube.shared.ui.resources.update_notifications_title
import com.github.libretube.util.AccessPolicy
import org.jetbrains.compose.resources.StringResource
import org.jetbrains.compose.resources.stringResource

internal val AutoUpdate = AppSettings.AutoUpdate
internal val UpdateNotifications = AppSettings.UpdateNotifications

/** What is on each page. The first pages say more, as that can be changed on them. */
private val Summaries =
    mapOf(
        SettingsDestination.GENERAL to Res.string.general_summary,
        SettingsDestination.APPEARANCE to Res.string.appearance_summary,
        SettingsDestination.PLAYER to Res.string.player_summary,
        SettingsDestination.AUDIO_VIDEO to Res.string.audio_video_summary,
        SettingsDestination.HISTORY to Res.string.history_summary,
        SettingsDestination.NOTIFICATIONS to Res.string.notify_new_streams,
        SettingsDestination.BACKUP to Res.string.backup_restore_summary,
    )

/** The list of all pages. */
internal fun LazyListScope.mainPage(
    controllers: SettingsControllers,
    host: SettingsHost,
    onOpen: (SettingsDestination) -> Unit,
) {
    items(SettingsCategories, { it.name }) { page ->
        val summary =
            when (page) {
                SettingsDestination.SAFETY -> safetySummary(controllers.safety.policy)
                SettingsDestination.UPDATES -> host.updateSummary
                else -> Summaries[page]?.let { stringResource(it) }
            }
        ClickableRow(stringResource(page.title), summary, { onOpen(page) }, icon = page.icon)
    }
    if (host.showCrashLog) item("crashlog") { HostRow(Res.string.crashlog, "crashlog", host) }
}

@Composable
private fun safetySummary(policy: AccessPolicy): String {
    val active =
        listOfNotNull(
            Res.string.allowlist_title.takeIf { policy.allowlistEnabled },
            Res.string.music_removal_title.takeIf { policy.musicRemovalEnabled },
            Res.string.screen_pin_title.takeIf { policy.screenPinEnabled },
            Res.string.lock_settings_title.takeIf { policy.settingsPinLockEnabled },
        )
    if (active.isEmpty()) return stringResource(Res.string.safety_summary_off)
    return stringResource(
        Res.string.safety_summary_on,
        active.map { stringResource(it) }.joinToString(),
    )
}

internal fun LazyListScope.safetyPage(
    controllers: SettingsControllers,
    supportsScreenPin: Boolean,
    onOpen: (SettingsDestination) -> Unit,
) {
    safetyRows(controllers.safety, supportsScreenPin)
    item("channel-rules") {
        ClickableRow(
            stringResource(Res.string.channel_rules),
            channelRulesSummaryText(controllers.channelRules.summary),
            { onOpen(SettingsDestination.CHANNEL_RULES) },
        )
    }
}

internal fun LazyListScope.updatesPage(settings: SettingsController, host: SettingsHost) {
    item("auto-update") {
        ToggleRow(
            stringResource(Res.string.auto_update_check_title),
            stringResource(Res.string.auto_update_check_summary),
            settings.read(AutoUpdate),
            {
                settings.write(AutoUpdate, it)
                host.onAutoUpdateChange(it)
            },
        )
    }
    item("update-notifications") {
        ToggleRow(
            stringResource(Res.string.update_notifications_title),
            stringResource(Res.string.update_notifications_summary),
            settings.read(UpdateNotifications),
            { settings.write(UpdateNotifications, it) },
        )
    }
    item("update") {
        ClickableRow(
            stringResource(Res.string.app_updates_check_title),
            host.updateSummary,
            { host.onAction(SettingsAction(SettingsHost.UPDATE_CHECK)) },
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
