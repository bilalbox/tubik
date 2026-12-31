package com.github.libretube.shared.ui.theme

import androidx.compose.material3.ColorScheme
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.test.junit4.v2.createComposeRule
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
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

    @Test
    fun `text and accents are readable on every surface`() = forEveryScheme { name, scheme ->
        val surfaces =
            listOf(
                scheme.surface,
                scheme.background,
                scheme.surfaceContainerLowest,
                scheme.surfaceContainerLow,
                scheme.surfaceContainer,
                scheme.surfaceContainerHigh,
            )
        val texts = listOf(scheme.onSurface, scheme.onSurfaceVariant, scheme.primary)
        surfaces.forEach { surface ->
            texts.forEach { assertReadable("$name on a surface", it, surface) }
        }
        assertReadable("$name on primary", scheme.onPrimary, scheme.primary)
        assertReadable(
            "$name on primaryContainer",
            scheme.onPrimaryContainer,
            scheme.primaryContainer,
        )
        assertReadable(
            "$name on secondaryContainer",
            scheme.onSecondaryContainer,
            scheme.secondaryContainer,
        )
    }

    @Test
    fun `no accent leaves Material's own surfaces in place`() = forEveryScheme { name, scheme ->
        val stock = if (name.endsWith("dark")) darkColorScheme() else lightColorScheme()
        assertNotEquals(name, stock.surface, scheme.surface)
        assertNotEquals(name, stock.surfaceContainerLow, scheme.surfaceContainerLow)
        assertNotEquals(name, stock.outlineVariant, scheme.outlineVariant)
        assertNotEquals(name, stock.secondary, scheme.secondary)
        assertNotEquals(name, stock.tertiary, scheme.tertiary)
    }

    private fun forEveryScheme(check: (String, ColorScheme) -> Unit) {
        val accents =
            with(AccentKeys) { listOf(TUBIK, RED, BLUE, YELLOW, GREEN, PURPLE, MONOCHROME, VIOLET) }
        accents.forEach { accent ->
            check("$accent light", resolveAccentColorScheme(accent, darkTheme = false))
            check("$accent dark", resolveAccentColorScheme(accent, darkTheme = true))
        }
    }

    private fun assertReadable(name: String, text: Color, surface: Color) {
        val (dark, light) = listOf(text.luminance(), surface.luminance()).sorted()
        val contrast = (light + 0.05f) / (dark + 0.05f)
        assertTrue("$name: $contrast", contrast >= 4.5f)
    }
}
