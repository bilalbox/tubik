package com.github.libretube.desktop

import com.github.libretube.constants.PreferenceKeys
import com.github.libretube.shared.ui.app.SettingsLock
import com.github.libretube.shared.ui.app.SettingsParts
import com.github.libretube.shared.ui.settings.ChannelRuleSets
import com.github.libretube.shared.ui.settings.ChannelRulesController
import com.github.libretube.shared.ui.settings.SafetyController
import com.github.libretube.shared.ui.settings.SettingsController
import com.github.libretube.shared.ui.settings.SettingsControllers
import com.github.libretube.util.AccessControl
import com.github.libretube.util.ChannelSettingSet
import kotlinx.coroutines.CoroutineScope

/** Everything the shared Settings need on desktop. */
internal fun desktopSettings(
    bootstrap: DesktopBootstrap,
    scope: CoroutineScope,
    outside: DesktopOutside,
    onAppearanceChanged: () -> Unit,
    update: DesktopUpdateController,
): SettingsParts {
    val accessControl = AccessControl.instance
    val lock = SettingsLock(accessControl)
    val host =
        DesktopSettingsHost(
            settings = bootstrap.settings,
            database = { bootstrap.database },
            scope = scope,
            updateChecker = bootstrap.updateChecker,
            onNotice = outside::notify,
            openWebsite = { outside.openLink(DesktopUpdateManifests.WEBSITE_URL) },
            onUpdateAvailable = update::present,
            onAppearanceChanged = onAppearanceChanged,
        )
    val rules =
        ChannelRuleSets(
            ChannelSettingSet.audioOnlyDefault,
            ChannelSettingSet.seriesOnlyFeedScope,
            ChannelSettingSet.mutedNotifications,
        )
    val controllers =
        SettingsControllers(
            SettingsController(bootstrap.settings, host::onEffect),
            SafetyController(accessControl, lock.pin),
            ChannelRulesController(accessControl, lock.pin, rules) {
                bootstrap.settings
                    .getString(PreferenceKeys.MUSIC_REMOVAL_DISABLED_CHANNELS, "")
                    .split(",")
                    .toSet()
            },
            lock.pin,
        )
    return SettingsParts(
        controllers,
        host,
        DesktopAboutHost(outside),
        lock,
        bootstrap::subscriptions,
    )
}
