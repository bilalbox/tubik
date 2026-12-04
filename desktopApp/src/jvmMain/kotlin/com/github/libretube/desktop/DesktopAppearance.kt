package com.github.libretube.desktop

import androidx.compose.material3.ColorScheme
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.setValue
import com.github.libretube.constants.PreferenceKeys
import com.github.libretube.data.settings.SettingsStore
import com.github.libretube.shared.ui.theme.AccentKeys
import com.github.libretube.shared.ui.theme.resolveAccentColorScheme
import com.github.libretube.shared.ui.theme.resolveDarkTheme

/** Appearance prefs for the desktop shell; bump [revision] so Compose re-reads the store. */
class DesktopAppearance(private val settings: SettingsStore) {
    var revision by mutableIntStateOf(0)
        private set

    fun notifyChanged() {
        revision++
    }

    fun isDark(systemDark: Boolean): Boolean =
        resolveDarkTheme(settings.getString(PreferenceKeys.THEME_MODE, "A"), systemDark)

    fun colorScheme(darkTheme: Boolean): ColorScheme {
        val accent =
            settings.getString(PreferenceKeys.ACCENT_COLOR, AccentKeys.TUBIK).ifEmpty {
                AccentKeys.TUBIK
            }
        val pure = settings.getBoolean(PreferenceKeys.PURE_THEME, false)
        return resolveAccentColorScheme(accent, darkTheme, pure)
    }
}
