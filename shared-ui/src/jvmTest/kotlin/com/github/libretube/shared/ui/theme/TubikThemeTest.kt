package com.github.libretube.shared.ui.theme

import androidx.compose.material3.LocalContentColor
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.test.junit4.v2.createComposeRule
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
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
        assertEquals(tubikDarkScheme.onSurface, textColor(dark = true))

    @Test
    fun `text without a Surface is dark on light`() =
        assertEquals(tubikLightScheme.onSurface, textColor(dark = false))

    @Test
    fun `tubik accent resolves website cream and charcoal`() {
        val light = resolveAccentColorScheme(AccentKeys.TUBIK, darkTheme = false)
        val dark = resolveAccentColorScheme(AccentKeys.TUBIK, darkTheme = true)
        assertEquals(tubikLightScheme.primary, light.primary)
        assertEquals(tubikLightScheme.background, light.background)
        assertEquals(tubikDarkScheme.primary, dark.primary)
        assertEquals(tubikDarkScheme.background, dark.background)
    }

    @Test
    fun `pure theme forces black or white surfaces`() {
        val light = resolveAccentColorScheme(AccentKeys.TUBIK, darkTheme = false, pureTheme = true)
        val dark = resolveAccentColorScheme(AccentKeys.TUBIK, darkTheme = true, pureTheme = true)
        assertEquals(Color.White, light.surface)
        assertEquals(Color.Black, dark.surface)
    }

    @Test
    fun `theme mode A follows system`() {
        assertTrue(resolveDarkTheme("A", systemDark = true))
        assertFalse(resolveDarkTheme("A", systemDark = false))
        assertFalse(resolveDarkTheme("L", systemDark = true))
        assertTrue(resolveDarkTheme("D", systemDark = false))
    }

    @Test
    fun `brand schemes preserve distinct surface container steps and visible dividers`() {
        listOf(tubikLightScheme, tubikDarkScheme).forEach { scheme ->
            val containers =
                listOf(
                    scheme.surfaceContainerLowest,
                    scheme.surfaceContainerLow,
                    scheme.surfaceContainer,
                    scheme.surfaceContainerHigh,
                    scheme.surfaceContainerHighest,
                )
            assertEquals(5, containers.toSet().size)
            assertTrue(scheme.outlineVariant != scheme.surfaceContainer)
            assertTrue(scheme.outlineVariant != scheme.surfaceContainerHigh)
        }
    }
}
