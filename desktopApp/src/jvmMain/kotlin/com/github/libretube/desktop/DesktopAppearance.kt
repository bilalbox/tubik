package com.github.libretube.desktop

import androidx.compose.material3.ColorScheme
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.setValue
import com.github.libretube.data.settings.SettingsStore
import com.github.libretube.domain.settings.AppSettings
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
        resolveDarkTheme(AppSettings.Theme.read(settings), systemDark)

    fun colorScheme(darkTheme: Boolean): ColorScheme {
        val accent =
            AppSettings.AccentColor.read(settings).ifEmpty {
                AccentKeys.TUBIK
            }
        val pure = AppSettings.PureTheme.read(settings)
        return resolveAccentColorScheme(accent, darkTheme, pure)
    }
}
