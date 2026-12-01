package com.github.libretube.shared.ui.theme

import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.test.junit4.v2.createComposeRule
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test

class TubikThemeTest {
    @get:Rule val compose = createComposeRule()

    private fun textColor(dark: Boolean): Color {
        var color = Color.Unspecified
        compose.setContent { TubikTheme(dark) { color = LocalContentColor.current } }
        compose.waitForIdle()
        return color
    }

    @Test
    fun `text without a Surface is light on dark`() =
        assertEquals(darkColorScheme().onSurface, textColor(dark = true))

    @Test
    fun `text without a Surface is dark on light`() =
        assertEquals(lightColorScheme().onSurface, textColor(dark = false))
}
