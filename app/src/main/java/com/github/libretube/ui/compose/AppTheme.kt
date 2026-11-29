package com.github.libretube.ui.compose

import android.content.Context
import androidx.compose.runtime.Composable
import com.github.libretube.helpers.ThemeHelper
import com.github.libretube.shared.ui.theme.TubikTheme

/** Hosts shared Compose UI with the theme mode the Views UI resolved for [context]. */
@Composable
fun AppTheme(context: Context, content: @Composable () -> Unit) {
    TubikTheme(darkTheme = ThemeHelper.isDarkMode(context), content = content)
}
