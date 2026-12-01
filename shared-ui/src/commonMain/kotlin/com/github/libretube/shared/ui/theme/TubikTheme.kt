package com.github.libretube.shared.ui.theme

import androidx.compose.material3.ColorScheme
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.unit.dp

/** Hosts pass [colorScheme] to carry over the user's accent, pure and dynamic colors. */
@Composable
fun TubikTheme(
    darkTheme: Boolean,
    colorScheme: ColorScheme = if (darkTheme) darkColorScheme() else lightColorScheme(),
    content: @Composable () -> Unit,
) {
    MaterialTheme(colorScheme = colorScheme) {
        // otherwise text is black wherever a host has no Surface, like in an Android sheet
        CompositionLocalProvider(LocalContentColor provides colorScheme.onSurface, content)
    }
}

/** Keeps lists readable on tablets and Chromebooks. */
internal val MaxContentWidth = 720.dp
