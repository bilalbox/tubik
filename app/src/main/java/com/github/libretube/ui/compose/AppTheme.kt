package com.github.libretube.ui.compose

import android.content.Context
import android.os.Build
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import com.github.libretube.domain.settings.AppSettings
import com.github.libretube.helpers.ThemeHelper
import com.github.libretube.helpers.value
import com.github.libretube.shared.ui.theme.AccentKeys
import com.github.libretube.shared.ui.theme.TubikTheme
import com.github.libretube.shared.ui.theme.pure
import com.github.libretube.shared.ui.theme.resolveAccentColorScheme

/** Hosts shared Compose UI with the accent, pure and dynamic colors the user chose. */
@Composable
fun AppTheme(context: Context, content: @Composable () -> Unit) {
    val dark = ThemeHelper.isDarkMode(context)
    val colors = remember(context) { appColorScheme(context, dark) }
    TubikTheme(dark, colors, content)
}

/** The shared colors, so that no color can be missing here; only Material You is Android's own. */
internal fun appColorScheme(context: Context, dark: Boolean): ColorScheme {
    val accent = AppSettings.AccentColor.value
    val isPure = AppSettings.PureTheme.value
    if (accent == AccentKeys.MATERIAL_YOU && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
        val scheme = if (dark) dynamicDarkColorScheme(context) else dynamicLightColorScheme(context)
        return if (isPure) scheme.pure(dark) else scheme
    }
    return resolveAccentColorScheme(accent, dark, isPure)
}
