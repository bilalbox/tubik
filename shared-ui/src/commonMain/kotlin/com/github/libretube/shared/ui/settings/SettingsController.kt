package com.github.libretube.shared.ui.settings

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.setValue
import com.github.libretube.constants.PreferenceKeys
import com.github.libretube.data.settings.SettingsStore
import com.github.libretube.domain.settings.SettingValue

/** What a changed setting requires from the host. */
enum class SettingsEffect {
    RESTART,
    RESCHEDULE_NOTIFICATIONS,
    CLEAR_SEARCH_HISTORY,
}

class SettingsController(
    private val store: SettingsStore,
    private val onEffect: (SettingsEffect) -> Unit,
) {
    // Stores are not observable; bumping this makes readers recompose.
    private var revision by mutableIntStateOf(0)

    fun <T> read(setting: SettingValue<T>): T {
        revision
        return setting.read(store)
    }

    fun isEnabled(row: SettingsRow): Boolean {
        revision
        return row.dependsOn?.isMet(store) != false
    }

    fun <T> write(setting: SettingValue<T>, value: T) {
        // Policy switches are only written by AccessControl, which checks the Parent PIN.
        require(setting.key !in PolicyKeys) { "${setting.key} must go through AccessControl" }
        setting.write(store, value)
        revision++
        effectOf(setting.key, value)?.let(onEffect)
    }

    fun refresh() {
        revision++
    }

    private fun effectOf(key: String, value: Any?): SettingsEffect? =
        when (key) {
            in RestartKeys -> SettingsEffect.RESTART
            in NotificationKeys -> SettingsEffect.RESCHEDULE_NOTIFICATIONS
            PreferenceKeys.SEARCH_HISTORY_TOGGLE ->
                SettingsEffect.CLEAR_SEARCH_HISTORY.takeIf { value == false }
            else -> null
        }

    private companion object {
        val PolicyKeys =
            setOf(
                PreferenceKeys.ALLOWLIST_ENABLED,
                PreferenceKeys.MUSIC_REMOVAL_ENABLED,
                PreferenceKeys.MUSIC_REMOVAL_DISABLED_CHANNELS,
                PreferenceKeys.SCREEN_PIN_ENABLED,
                PreferenceKeys.SETTINGS_PIN_LOCK_ENABLED,
            )
        val RestartKeys =
            setOf(
                PreferenceKeys.LANGUAGE,
                PreferenceKeys.ORIENTATION,
                PreferenceKeys.THEME_MODE,
                PreferenceKeys.PURE_THEME,
                PreferenceKeys.ACCENT_COLOR,
            )
        val NotificationKeys =
            setOf(
                PreferenceKeys.NOTIFICATION_ENABLED,
                PreferenceKeys.CHECKING_FREQUENCY,
                PreferenceKeys.REQUIRED_NETWORK,
            )
    }
}
