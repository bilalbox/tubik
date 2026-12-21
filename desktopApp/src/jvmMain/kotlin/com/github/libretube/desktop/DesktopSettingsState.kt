package com.github.libretube.desktop

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.github.libretube.constants.PreferenceKeys
import com.github.libretube.shared.ui.pin.ParentPinController
import com.github.libretube.shared.ui.settings.ChannelRuleSets
import com.github.libretube.shared.ui.settings.ChannelRulesController
import com.github.libretube.shared.ui.settings.SafetyController
import com.github.libretube.shared.ui.settings.SettingsController
import com.github.libretube.shared.ui.settings.SettingsControllers
import com.github.libretube.shared.ui.settings.SettingsDestination
import com.github.libretube.util.AccessControl
import com.github.libretube.util.ChannelSettingSet
import com.github.libretube.util.ProtectedAction
import kotlinx.coroutines.CoroutineScope

/** What the desktop Settings window holds, mirroring Android's `SettingsActivity`. */
@Suppress("LongParameterList") // Bootstrap/scope/accessControl/callbacks stay discrete.
class DesktopSettingsState
internal constructor(
    private val bootstrap: DesktopBootstrap,
    scope: CoroutineScope,
    private val accessControl: AccessControl = AccessControl.instance,
    onNotice: (String) -> Unit = {},
    onAppearanceChanged: () -> Unit = {},
    updateController: DesktopUpdateController? = null,
) {
    val pin = ParentPinController(accessControl)
    private val openWebsite: () -> Unit = {
        DesktopOutside(onNotice).openLink(DesktopUpdateManifests.WEBSITE_URL)
    }
    internal val update =
        updateController
            ?: DesktopUpdateController(
                scope = scope,
                updateChecker = bootstrap.updateChecker,
                updatesDir = bootstrap.cacheDir.resolve("updates"),
                openWebsite = openWebsite,
                onNotice = onNotice,
            )
    val host =
        DesktopSettingsHost(
            settings = bootstrap.settings,
            database = { bootstrap.database },
            scope = scope,
            updateChecker = bootstrap.updateChecker,
            onNotice = onNotice,
            openWebsite = openWebsite,
            onUpdateAvailable = update::present,
            onAppearanceChanged = onAppearanceChanged,
        )
    val controllers =
        SettingsControllers(
            SettingsController(bootstrap.settings, host::onEffect),
            SafetyController(accessControl, pin),
            ChannelRulesController(
                accessControl,
                pin,
                ChannelRuleSets(
                    ChannelSettingSet.audioOnlyDefault,
                    ChannelSettingSet.seriesOnlyFeedScope,
                    ChannelSettingSet.mutedNotifications,
                ),
            ) {
                bootstrap.settings
                    .getString(PreferenceKeys.MUSIC_REMOVAL_DISABLED_CHANNELS, "")
                    .split(",")
                    .toSet()
            },
            pin,
        )

    var unlocked by mutableStateOf(false)
        private set

    var destination by mutableStateOf(SettingsDestination.MAIN)

    /** Asks for the Parent PIN when Settings are locked; otherwise opens them at once. */
    fun requestUnlock() =
        accessControl.authorize(ProtectedAction.OpenSettings, pin) { unlocked = true }

    suspend fun refresh() {
        controllers.safety.refresh()
        controllers.settings.refresh()
        controllers.channelRules.load(bootstrap.subscriptions())
    }
}
