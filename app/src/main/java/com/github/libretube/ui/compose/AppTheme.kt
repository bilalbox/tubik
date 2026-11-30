package com.github.libretube.ui.compose

import android.content.Context
import androidx.annotation.AttrRes
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.graphics.Color
import com.github.libretube.helpers.ThemeHelper
import com.github.libretube.shared.ui.theme.TubikTheme
import com.google.android.material.R as MaterialR

/** Hosts shared Compose UI with the colors the Views theme resolved for [context]. */
@Composable
fun AppTheme(context: Context, content: @Composable () -> Unit) {
    val dark = ThemeHelper.isDarkMode(context)
    val colors = remember(context) { viewColorScheme(context, dark) }
    TubikTheme(dark, colors, content)
}

/** Reads accent, pure and dynamic colors from the theme [ThemeHelper.updateTheme] applied. */
internal fun viewColorScheme(context: Context, dark: Boolean): ColorScheme {
    fun color(@AttrRes attr: Int) = Color(ThemeHelper.getThemeColor(context, attr))
    val base = if (dark) darkColorScheme() else lightColorScheme()
    return base.copy(
        primary = color(androidx.appcompat.R.attr.colorPrimary),
        onPrimary = color(MaterialR.attr.colorOnPrimary),
        primaryContainer = color(MaterialR.attr.colorPrimaryContainer),
        onPrimaryContainer = color(MaterialR.attr.colorOnPrimaryContainer),
        secondaryContainer = color(MaterialR.attr.colorSecondaryContainer),
        onSecondaryContainer = color(MaterialR.attr.colorOnSecondaryContainer),
        background = color(android.R.attr.colorBackground),
        onBackground = color(MaterialR.attr.colorOnSurface),
        surface = color(MaterialR.attr.colorSurface),
        onSurface = color(MaterialR.attr.colorOnSurface),
        surfaceVariant = color(MaterialR.attr.colorSurfaceVariant),
        onSurfaceVariant = color(MaterialR.attr.colorOnSurfaceVariant),
        surfaceContainer = color(MaterialR.attr.colorSurfaceContainer),
        surfaceContainerHigh = color(MaterialR.attr.colorSurfaceContainerHigh),
        surfaceContainerHighest = color(MaterialR.attr.colorSurfaceContainerHighest),
        outline = color(MaterialR.attr.colorOutline),
        error = color(androidx.appcompat.R.attr.colorError),
    )
}
