package com.github.libretube.shared.ui.settings

import com.github.libretube.shared.ui.resources.Res
import com.github.libretube.shared.ui.resources.history
import com.github.libretube.shared.ui.resources.search_history
import com.github.libretube.shared.ui.resources.search_history_summary
import com.github.libretube.shared.ui.resources.watch_history
import com.github.libretube.shared.ui.resources.watch_history_summary
import com.github.libretube.shared.ui.resources.watch_positions_title

internal fun historyPage() =
    SettingsPage(
        title = Res.string.history,
        sections =
            listOf(
                SettingsSection(Res.string.history, historyRows1()),
            ),
    )

private fun historyRows1() =
    listOf(
        SwitchRow(
            Res.string.search_history,
            BooleanSetting("search_history_toggle", true),
            summary = Res.string.search_history_summary,
        ),
        SwitchRow(
            Res.string.watch_history,
            BooleanSetting("watch_history_toggle", true),
            summary = Res.string.watch_history_summary,
        ),
        ChoiceRow(
            Res.string.watch_positions_title,
            StringSetting("watch_positions", "always"),
            WatchPositionOptions,
        ),
    )
