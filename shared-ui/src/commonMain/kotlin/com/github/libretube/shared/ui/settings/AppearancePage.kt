package com.github.libretube.shared.ui.settings

import com.github.libretube.domain.settings.AppSettings
import com.github.libretube.shared.ui.resources.Res
import com.github.libretube.shared.ui.resources.app_theme
import com.github.libretube.shared.ui.resources.appearance
import com.github.libretube.shared.ui.resources.color_accent
import com.github.libretube.shared.ui.resources.grid
import com.github.libretube.shared.ui.resources.grid_landscape
import com.github.libretube.shared.ui.resources.layout
import com.github.libretube.shared.ui.resources.navigation_bar
import com.github.libretube.shared.ui.resources.pure_theme
import com.github.libretube.shared.ui.resources.pure_theme_summary

internal fun appearancePage(platform: PlatformDefaults) =
    SettingsPage(
        title = Res.string.appearance,
        sections =
            listOf(
                SettingsSection(Res.string.appearance, appearanceRows1()),
                SettingsSection(Res.string.layout, appearanceRows2(platform)),
            ),
    )

private fun appearanceRows1() =
    listOf(
        ChoiceRow(Res.string.app_theme, AppSettings.Theme, ThemesOptions),
        SwitchRow(
            Res.string.pure_theme,
            AppSettings.PureTheme,
            summary = Res.string.pure_theme_summary,
        ),
        ChoiceRow(Res.string.color_accent, AppSettings.AccentColor, AccentsOptions),
    )

private fun appearanceRows2(platform: PlatformDefaults) =
    listOf(
        ActionRow(Res.string.navigation_bar, "navbar_items"),
        ChoiceRow(
            Res.string.grid,
            AppSettings.GridColumns.copy(default = platform.gridColumns),
            GridOptions,
        ),
        ChoiceRow(
            Res.string.grid_landscape,
            AppSettings.GridColumnsLandscape.copy(default = platform.gridColumnsLandscape),
            GridOptions,
        ),
    )
