package com.github.libretube.ui.activities

import android.content.Intent
import android.os.Bundle
import androidx.activity.addCallback
import androidx.annotation.VisibleForTesting
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.ComposeView
import androidx.lifecycle.lifecycleScope
import com.github.libretube.constants.PreferenceKeys
import com.github.libretube.db.DatabaseHolder
import com.github.libretube.helpers.PreferenceHelper
import com.github.libretube.shared.ui.pin.ParentPinController
import com.github.libretube.shared.ui.pin.ParentPinDialog
import com.github.libretube.shared.ui.settings.ChannelRuleSets
import com.github.libretube.shared.ui.settings.ChannelRulesController
import com.github.libretube.shared.ui.settings.SafetyController
import com.github.libretube.shared.ui.settings.SettingsController
import com.github.libretube.shared.ui.settings.SettingsControllers
import com.github.libretube.shared.ui.settings.SettingsDestination
import com.github.libretube.shared.ui.settings.SettingsScreen
import com.github.libretube.ui.base.BaseActivity
import com.github.libretube.ui.compose.AndroidSettingsHost
import com.github.libretube.ui.compose.AppTheme
import com.github.libretube.util.AccessControl
import com.github.libretube.util.ChannelSettingSet
import com.github.libretube.util.ProtectedAction
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class SettingsActivity : BaseActivity() {
    @VisibleForTesting
    internal var unlocked by mutableStateOf(false)
        private set

    @VisibleForTesting
    internal var destination by mutableStateOf(SettingsDestination.MAIN)
        private set

    private var pendingOpenUpdateDialog = false
    private lateinit var host: AndroidSettingsHost
    @VisibleForTesting internal lateinit var controllers: SettingsControllers

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        unlocked = savedInstanceState?.getBoolean(STATE_PIN_UNLOCKED) == true
        destination =
            savedInstanceState?.getString(STATE_DESTINATION)?.let(SettingsDestination::valueOf)
                ?: SettingsDestination.MAIN
        pendingOpenUpdateDialog =
            savedInstanceState?.getBoolean(STATE_PENDING_UPDATE_DIALOG)
                ?: (redirect(intent) == REDIRECT_TO_UPDATE_SETTINGS)
        if (savedInstanceState == null && redirect(intent) == REDIRECT_TO_INTENT_SETTINGS) {
            destination = SettingsDestination.HISTORY
        }

        host =
            AndroidSettingsHost(this) { setting, color ->
                controllers.settings.write(setting, color)
            }
        controllers = createControllers()
        onBackPressedDispatcher.addCallback(this) { navigateBack() }

        setContentView(
            ComposeView(this).apply {
                setContent {
                    AppTheme(this@SettingsActivity) {
                        // Nothing but the PIN dialog is composed until Settings is unlocked.
                        if (unlocked) {
                            SettingsScreen(
                                destination,
                                controllers,
                                host,
                                { destination = it },
                                ::navigateBack,
                            )
                        } else {
                            ParentPinDialog(controllers.pin)
                        }
                    }
                }
            },
        )
        if (unlocked) openPendingUpdateDialog() else requestUnlock()
    }

    private fun createControllers(): SettingsControllers {
        val accessControl = AccessControl.instance
        val pin = ParentPinController(accessControl)
        val rules =
            ChannelRuleSets(
                ChannelSettingSet.audioOnlyDefault,
                ChannelSettingSet.seriesOnlyFeedScope,
                ChannelSettingSet.mutedNotifications,
            )
        return SettingsControllers(
            SettingsController(PreferenceHelper.settingsStore) { host.onEffect(it) },
            SafetyController(accessControl, pin),
            ChannelRulesController(accessControl, pin, rules) {
                PreferenceHelper.getString(PreferenceKeys.MUSIC_REMOVAL_DISABLED_CHANNELS, "")
                    .split(",")
                    .toSet()
            },
            pin,
        )
    }

    private fun requestUnlock() =
        AccessControl.instance.authorize(
            ProtectedAction.OpenSettings,
            controllers.pin,
            onCancelled = ::finish,
        ) {
            unlocked = true
            openPendingUpdateDialog()
        }

    private fun navigateBack() {
        if (destination == SettingsDestination.MAIN) finish()
        else destination = SettingsDestination.MAIN
    }

    override fun onResume() {
        super.onResume()
        controllers.safety.refresh()
        controllers.settings.refresh()
        host.refresh()
        lifecycleScope.launch {
            val subscriptions =
                withContext(Dispatchers.IO) {
                    DatabaseHolder.Database.localSubscriptionDao().getAll()
                }
            controllers.channelRules.load(subscriptions)
        }
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putBoolean(STATE_PIN_UNLOCKED, unlocked)
        outState.putBoolean(STATE_PENDING_UPDATE_DIALOG, pendingOpenUpdateDialog)
        outState.putString(STATE_DESTINATION, destination.name)
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        if (redirect(intent) == REDIRECT_TO_UPDATE_SETTINGS) {
            pendingOpenUpdateDialog = true
            if (unlocked) openPendingUpdateDialog()
        }
    }

    private fun openPendingUpdateDialog() {
        if (!pendingOpenUpdateDialog) return
        pendingOpenUpdateDialog = false
        destination = SettingsDestination.MAIN
        host.showUpdateDialog()
    }

    private fun redirect(intent: Intent): String? = intent.getStringExtra(REDIRECT_KEY)

    companion object {
        const val REDIRECT_KEY = "redirect"
        const val REDIRECT_TO_INTENT_SETTINGS = "intent_settings"
        const val REDIRECT_TO_UPDATE_SETTINGS = "update_settings"
        private const val STATE_PIN_UNLOCKED = "state_pin_unlocked"
        private const val STATE_PENDING_UPDATE_DIALOG = "state_pending_update_dialog"
        private const val STATE_DESTINATION = "state_destination"
    }
}
