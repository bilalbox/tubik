package com.github.libretube.desktop

import com.github.libretube.constants.PreferenceKeys
import com.github.libretube.data.settings.SettingsStore
import com.github.libretube.db.AppDatabase
import com.github.libretube.shared.ui.settings.BackupRequest
import com.github.libretube.shared.ui.settings.ChoiceRow
import com.github.libretube.shared.ui.settings.Option
import com.github.libretube.shared.ui.settings.Options
import com.github.libretube.shared.ui.settings.PlatformDefaults
import com.github.libretube.shared.ui.settings.SettingsAction
import com.github.libretube.shared.ui.settings.SettingsEffect
import com.github.libretube.shared.ui.settings.SettingsHost
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

/**
 * Desktop side of the shared Settings screens. Backups, update checks and notifications arrive with
 * plans 035 and 036; until then their rows do nothing.
 */
class DesktopSettingsHost(
    private val settings: SettingsStore,
    private val database: () -> AppDatabase,
    private val scope: CoroutineScope,
    private val io: CoroutineDispatcher = Dispatchers.IO,
) : SettingsHost {
    override val updateSummary: String = ""
    override val showCrashLog: Boolean = false
    override val supportsScreenPin: Boolean = false
    override val platformDefaults =
        PlatformDefaults(
            orientation = "",
            gridColumns = DEFAULT_GRID_COLUMNS,
            gridColumnsLandscape = DEFAULT_GRID_COLUMNS,
        )

    override fun options(row: ChoiceRow): List<Option>? =
        when (row.key) {
            // Material You needs Android's wallpaper colors.
            PreferenceKeys.ACCENT_COLOR ->
                (row.options as Options.Fixed).items.filter { it.value != MATERIAL_YOU }
            else -> null
        }

    override fun onAction(row: SettingsAction) {
        if (row.key == PreferenceKeys.RESET_SETTINGS) settings.clear()
    }

    override fun onBackup(request: BackupRequest) = Unit

    override fun onAutoUpdateChange(enabled: Boolean) = Unit

    fun onEffect(effect: SettingsEffect) {
        when (effect) {
            SettingsEffect.CLEAR_SEARCH_HISTORY ->
                scope.launch(io) { database().searchHistoryDao().deleteAll() }
            // Language and theme are read at start, as on Android; notifications come in 035.
            SettingsEffect.RESTART,
            SettingsEffect.RESCHEDULE_NOTIFICATIONS -> Unit
        }
    }

    private companion object {
        const val MATERIAL_YOU = "my"
        const val DEFAULT_GRID_COLUMNS = "4"
    }
}
