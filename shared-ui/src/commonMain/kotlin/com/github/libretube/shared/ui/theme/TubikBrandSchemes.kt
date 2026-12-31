@file:Suppress(
    "MagicNumber",
) // Website / Android accent hex tokens are the palette source of truth.

package com.github.libretube.shared.ui.theme

import androidx.compose.material3.ColorScheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp

/** Website cream/red brand palette as Material 3 schemes (light = cream, dark = warm charcoal). */
val tubikLightScheme: ColorScheme =
    lightColorScheme(
        primary = Color(0xFFB92237),
        onPrimary = Color(0xFFFFFFFF),
        primaryContainer = Color(0xFFFEE0AE),
        onPrimaryContainer = Color(0xFF3D0B08),
        secondary = Color(0xFF97192B),
        onSecondary = Color(0xFFFFFFFF),
        secondaryContainer = Color(0xFFF1E2CC),
        onSecondaryContainer = Color(0xFF3D0B08),
        tertiary = Color(0xFFC4511E),
        onTertiary = Color(0xFFFFFFFF),
        tertiaryContainer = Color(0xFFF8DFC0),
        onTertiaryContainer = Color(0xFF3D1704),
        background = Color(0xFFFEF6E8),
        onBackground = Color(0xFF3D0B08),
        surface = Color(0xFFFEF6E8),
        onSurface = Color(0xFF3D0B08),
        surfaceVariant = Color(0xFFF3E6D2),
        onSurfaceVariant = Color(0xFF6B3632),
        surfaceContainerLowest = Color(0xFFFFFDF9),
        surfaceContainerLow = Color(0xFFF8EFE0),
        surfaceContainer = Color(0xFFF3E6D2),
        surfaceContainerHigh = Color(0xFFECDBC3),
        surfaceContainerHighest = Color(0xFFE4D0B4),
        outline = Color(0xFF8C6258),
        outlineVariant = Color(0xFFDCCAB2),
        inverseSurface = Color(0xFF1A100F),
        inverseOnSurface = Color(0xFFFAEBD8),
        inversePrimary = Color(0xFFF05A6E),
        error = Color(0xFFBA1A1A),
        onError = Color(0xFFFFFFFF),
        errorContainer = Color(0xFFFFDAD6),
        onErrorContainer = Color(0xFF410002),
    )

val tubikDarkScheme: ColorScheme =
    darkColorScheme(
        primary = Color(0xFFF05A6E),
        onPrimary = Color(0xFF3D0B08),
        primaryContainer = Color(0xFF97192B),
        onPrimaryContainer = Color(0xFFFAEBD8),
        secondary = Color(0xFFF05A6E),
        onSecondary = Color(0xFF3D0B08),
        secondaryContainer = Color(0xFF3D2621),
        onSecondaryContainer = Color(0xFFFAEBD8),
        tertiary = Color(0xFFF57A49),
        onTertiary = Color(0xFF3D0B08),
        tertiaryContainer = Color(0xFF472A1E),
        onTertiaryContainer = Color(0xFFF7C659),
        background = Color(0xFF1A100F),
        onBackground = Color(0xFFFAEBD8),
        surface = Color(0xFF1A100F),
        onSurface = Color(0xFFFAEBD8),
        surfaceVariant = Color(0xFF2A1B18),
        onSurfaceVariant = Color(0xFFD7B8AB),
        surfaceContainerLowest = Color(0xFF120A09),
        surfaceContainerLow = Color(0xFF211513),
        surfaceContainer = Color(0xFF2A1B18),
        surfaceContainerHigh = Color(0xFF352320),
        surfaceContainerHighest = Color(0xFF422C28),
        outline = Color(0xFF9E7F75),
        outlineVariant = Color(0xFF523832),
        inverseSurface = Color(0xFFFAEBD8),
        inverseOnSurface = Color(0xFF1A100F),
        inversePrimary = Color(0xFFB92237),
        error = Color(0xFFFFB4AB),
        onError = Color(0xFF690005),
        errorContainer = Color(0xFF93000A),
        onErrorContainer = Color(0xFFFFDAD6),
    )

/** Preference / preview accent keys used by Appearance settings. */
object AccentKeys {
    const val TUBIK = "tubik"
    const val MATERIAL_YOU = "my"
    const val RED = "red"
    const val BLUE = "blue"
    const val YELLOW = "yellow"
    const val GREEN = "green"
    const val PURPLE = "purple"
    const val MONOCHROME = "monochrome"
    const val VIOLET = "violet"
}

/** The colors of every Compose screen in both apps, except for Android's Material You. */
fun resolveAccentColorScheme(
    accent: String,
    darkTheme: Boolean,
    pureTheme: Boolean = false,
): ColorScheme {
    val base =
        when (accent) {
            AccentKeys.TUBIK,
            AccentKeys.MATERIAL_YOU,
            "" -> if (darkTheme) tubikDarkScheme else tubikLightScheme
            else -> tintedStockScheme(accent, darkTheme)
        }
    return if (pureTheme) base.pure(darkTheme) else base
}

/** Theme mode preference: A = follow system, L = light, D = dark. */
fun resolveDarkTheme(themeMode: String, systemDark: Boolean): Boolean =
    when (themeMode) {
        "L" -> false
        "D" -> true
        else -> systemDark
    }

private fun tintedStockScheme(accent: String, darkTheme: Boolean): ColorScheme {
    val tint =
        accentTints[accent]?.let { if (darkTheme) it.dark else it.light } ?: tubikTint(darkTheme)
    val stock = if (darkTheme) darkColorScheme() else lightColorScheme()
    return stock
        .copy(
            primary = tint.primary,
            onPrimary = tint.onPrimary,
            primaryContainer = tint.primaryContainer,
            onPrimaryContainer = tint.onPrimaryContainer,
            secondary = tint.primary,
            onSecondary = tint.onPrimary,
            secondaryContainer = tint.primaryContainer,
            onSecondaryContainer = tint.onPrimaryContainer,
            tertiary = tint.primary,
            onTertiary = tint.onPrimary,
            tertiaryContainer = tint.primaryContainer,
            onTertiaryContainer = tint.onPrimaryContainer,
            inversePrimary = tint.inversePrimary,
        )
        .withNeutralsOf(tint.primary, darkTheme)
}

/** Replaces Material's lavender greys with greys that lean towards [tint]. */
private fun ColorScheme.withNeutralsOf(tint: Color, darkTheme: Boolean): ColorScheme {
    val paper = if (darkTheme) Color(0xFF111111) else Color.White
    val ink = if (darkTheme) Color(0xFFEDEDED) else Color(0xFF1B1B1B)
    val softInk = if (darkTheme) Color(0xFFC6C6C6) else Color(0xFF454545)
    val line = if (darkTheme) Color(0xFF444444) else Color(0xFFCBCBCB)
    val surface = lerp(paper, tint, if (darkTheme) 0.02f else 0.03f)
    val container = lerp(paper, tint, 0.08f)
    return copy(
        background = surface,
        onBackground = ink,
        surface = surface,
        onSurface = ink,
        surfaceVariant = container,
        onSurfaceVariant = lerp(softInk, tint, 0.15f),
        surfaceContainerLowest = paper,
        surfaceContainerLow = lerp(paper, tint, 0.05f),
        surfaceContainer = container,
        surfaceContainerHigh = lerp(paper, tint, if (darkTheme) 0.12f else 0.11f),
        surfaceContainerHighest = lerp(paper, tint, if (darkTheme) 0.16f else 0.14f),
        outline = lerp(softInk, tint, 0.3f),
        outlineVariant = lerp(line, tint, 0.15f),
        inverseSurface = ink,
        inverseOnSurface = paper,
    )
}

private data class AccentTint(
    val primary: Color,
    val onPrimary: Color,
    val primaryContainer: Color,
    val onPrimaryContainer: Color,
    val inversePrimary: Color,
)

private data class AccentPair(val light: AccentTint, val dark: AccentTint)

private fun tubikTint(darkTheme: Boolean): AccentTint {
    val scheme = if (darkTheme) tubikDarkScheme else tubikLightScheme
    return AccentTint(
        scheme.primary,
        scheme.onPrimary,
        scheme.primaryContainer,
        scheme.onPrimaryContainer,
        scheme.inversePrimary,
    )
}

private val accentTints: Map<String, AccentPair> =
    mapOf(
        AccentKeys.RED to
            AccentPair(
                AccentTint(
                    Color(0xFF9F4034),
                    Color(0xFFFFFFFF),
                    Color(0xFFFFDAD5),
                    Color(0xFF410000),
                    Color(0xFFFFB4A9),
                ),
                AccentTint(
                    Color(0xFFFFB4A9),
                    Color(0xFF61120C),
                    Color(0xFF7F291F),
                    Color(0xFFFFDAD5),
                    Color(0xFF9F4034),
                ),
            ),
        AccentKeys.BLUE to
            AccentPair(
                AccentTint(
                    Color(0xFF0058CB),
                    Color(0xFFFFFFFF),
                    Color(0xFFD9E2FF),
                    Color(0xFF001945),
                    Color(0xFFAFC6FF),
                ),
                AccentTint(
                    Color(0xFFAFC6FF),
                    Color(0xFF002E6B),
                    Color(0xFF004397),
                    Color(0xFFD9E2FF),
                    Color(0xFF0058CB),
                ),
            ),
        AccentKeys.YELLOW to
            AccentPair(
                AccentTint(
                    Color(0xFF745B00),
                    Color(0xFFFFFFFF),
                    Color(0xFFFFE08D),
                    Color(0xFF241A00),
                    Color(0xFFE9C349),
                ),
                AccentTint(
                    Color(0xFFE9C349),
                    Color(0xFF3D2F00),
                    Color(0xFF584400),
                    Color(0xFFFFE08D),
                    Color(0xFF745B00),
                ),
            ),
        AccentKeys.GREEN to
            AccentPair(
                AccentTint(
                    Color(0xFF3E6A00),
                    Color(0xFFFFFFFF),
                    Color(0xFFB9F474),
                    Color(0xFF0D2000),
                    Color(0xFF9ED75B),
                ),
                AccentTint(
                    Color(0xFF9ED75B),
                    Color(0xFF1F3700),
                    Color(0xFF2E5000),
                    Color(0xFFB9F474),
                    Color(0xFF3E6A00),
                ),
            ),
        AccentKeys.PURPLE to
            AccentPair(
                AccentTint(
                    Color(0xFF9B3489),
                    Color(0xFFFFFFFF),
                    Color(0xFFFFD7F0),
                    Color(0xFF3A0034),
                    Color(0xFFFFACE7),
                ),
                AccentTint(
                    Color(0xFFFFACE7),
                    Color(0xFF5F0054),
                    Color(0xFF7E1A6E),
                    Color(0xFFFFD7F0),
                    Color(0xFF9B3489),
                ),
            ),
        AccentKeys.MONOCHROME to
            AccentPair(
                AccentTint(
                    Color(0xFF616161),
                    Color(0xFFFFFFFF),
                    Color(0xFFDCDCDC),
                    Color(0xFF272727),
                    Color(0xFFC1C1C1),
                ),
                AccentTint(
                    Color(0xFF959595),
                    Color(0xFF161616),
                    Color(0xFF4D4D4D),
                    Color(0xFFDCDCDC),
                    Color(0xFF616161),
                ),
            ),
        AccentKeys.VIOLET to
            AccentPair(
                AccentTint(
                    Color(0xFF714AAA),
                    Color(0xFFFFFFFF),
                    Color(0xFFEDDCFF),
                    Color(0xFF290055),
                    Color(0xFFD7BAFF),
                ),
                AccentTint(
                    Color(0xFFD7BAFF),
                    Color(0xFF411478),
                    Color(0xFF593090),
                    Color(0xFFEDDCFF),
                    Color(0xFF714AAA),
                ),
            ),
    )

/** The same accent on pure black or white. */
fun ColorScheme.pure(darkTheme: Boolean): ColorScheme {
    val surface = if (darkTheme) Color.Black else Color.White
    val onSurface = if (darkTheme) Color.White else Color.Black
    val lowest = surface
    val low = if (darkTheme) Color(0xFF0D0D0D) else Color(0xFFF7F7F7)
    val container = if (darkTheme) Color(0xFF141414) else Color(0xFFEFEFEF)
    val high = if (darkTheme) Color(0xFF1E1E1E) else Color(0xFFE6E6E6)
    val highest = if (darkTheme) Color(0xFF282828) else Color(0xFFDCDCDC)
    val outlineVariant = if (darkTheme) Color(0xFF2E2E2E) else Color(0xFFD4D4D4)
    return copy(
        background = surface,
        onBackground = onSurface,
        surface = surface,
        onSurface = onSurface,
        surfaceVariant = container,
        surfaceContainerLowest = lowest,
        surfaceContainerLow = low,
        surfaceContainer = container,
        surfaceContainerHigh = high,
        surfaceContainerHighest = highest,
        outlineVariant = outlineVariant,
    )
}
