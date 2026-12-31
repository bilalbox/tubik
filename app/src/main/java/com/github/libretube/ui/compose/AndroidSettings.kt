package com.github.libretube.ui.compose

import com.github.libretube.constants.PreferenceKeys
import com.github.libretube.domain.DomainRuntime
import com.github.libretube.helpers.PreferenceHelper
import com.github.libretube.shared.ui.app.SettingsLock
import com.github.libretube.shared.ui.app.SettingsParts
import com.github.libretube.shared.ui.settings.ChannelRuleSets
import com.github.libretube.shared.ui.settings.ChannelRulesController
import com.github.libretube.shared.ui.settings.SafetyController
import com.github.libretube.shared.ui.settings.SettingsController
import com.github.libretube.shared.ui.settings.SettingsControllers
import com.github.libretube.ui.base.BaseActivity
import com.github.libretube.util.AccessControl
import com.github.libretube.util.ChannelSettingSet
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** The Settings of [activity]. Call while it is created, as they let the user pick files. */
internal fun androidSettings(activity: BaseActivity): SettingsParts {
    val accessControl = AccessControl.instance
    val lock = SettingsLock(accessControl)
    val host = AndroidSettingsHost(activity)
    val rules =
        ChannelRuleSets(
            ChannelSettingSet.audioOnlyDefault,
            ChannelSettingSet.seriesOnlyFeedScope,
            ChannelSettingSet.mutedNotifications,
        )
    val controllers =
        SettingsControllers(
            SettingsController(PreferenceHelper.settingsStore) { host.onEffect(it) },
            SafetyController(accessControl, lock.pin),
            ChannelRulesController(accessControl, lock.pin, rules) {
                PreferenceHelper.getString(PreferenceKeys.MUSIC_REMOVAL_DISABLED_CHANNELS, "")
                    .split(",")
                    .toSet()
            },
            lock.pin,
        )
    return SettingsParts(controllers, host, AndroidAboutHost(activity), lock) {
        withContext(Dispatchers.IO) { DomainRuntime.database().localSubscriptionDao().getAll() }
    }
}
