package com.github.libretube.desktop

import com.github.libretube.constants.PreferenceKeys
import com.github.libretube.data.settings.SettingsStore
import com.github.libretube.db.AppDatabase
import com.github.libretube.domain.settings.AppSettings
import com.github.libretube.shared.ui.settings.BackupRequest
import com.github.libretube.shared.ui.settings.ChoiceRow
import com.github.libretube.shared.ui.settings.Option
import com.github.libretube.shared.ui.settings.Options
import com.github.libretube.shared.ui.settings.PlatformDefaults
import com.github.libretube.shared.ui.settings.SettingsAction
import com.github.libretube.shared.ui.settings.SettingsEffect
import com.github.libretube.shared.ui.settings.SettingsHost
import com.github.libretube.shared.ui.settings.captionLanguageOptions
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

/**
 * Desktop side of the shared Settings screens. Update checks use the process-scoped
 * [DesktopUpdateChecker]; notification reschedule is a no-op (in-app scheduler reads prefs live).
 */
@Suppress("LongParameterList") // Settings/db/scope/updater/notice/link/io are independent ports.
class DesktopSettingsHost(
    private val settings: SettingsStore,
    private val database: () -> AppDatabase,
    private val scope: CoroutineScope,
    private val updateChecker: DesktopUpdateChecker,
    private val onNotice: (String) -> Unit = {},
    private val openWebsite: () -> Unit = {},
    private val onAppearanceChanged: () -> Unit = {},
    private val onUpdateAvailable: (DesktopUpdateManifest) -> Unit = { manifest ->
        onNotice("Tubik Desktop ${manifest.version} is available")
        openWebsite()
    },
    private val io: CoroutineDispatcher = Dispatchers.IO,
) : SettingsHost {
    override val updateSummary: String = "Current version: ${DesktopVersion.NAME}"
    override val showCrashLog: Boolean = false
    override val supportsScreenPin: Boolean = false
    override val platformDefaults =
        PlatformDefaults(
            orientation = "",
            gridColumns = DEFAULT_GRID_COLUMNS,
            gridColumnsLandscape = DEFAULT_GRID_COLUMNS,
        )

    override val supportedSettings = AppSettings.OnDesktop

    /** The navigation bar editor and the system's caption settings are Android's. */
    override fun canRun(action: SettingsAction) = action.key == PreferenceKeys.RESET_SETTINGS

    override fun options(row: ChoiceRow): List<Option>? =
        when (row.key) {
            PreferenceKeys.DEFAULT_SUBTITLE -> captionLanguageOptions()
            // Material You needs Android's wallpaper colors.
            PreferenceKeys.ACCENT_COLOR ->
                (row.options as Options.Fixed).items.filter { it.value != MATERIAL_YOU }
            else -> null
        }

    override fun onAction(row: SettingsAction) {
        when (row.key) {
            PreferenceKeys.RESET_SETTINGS -> settings.clear()
            "app_update_check" ->
                scope.launch(io) {
                    when (val result = updateChecker.fetchAndEvaluate()) {
                        is DesktopUpdateResult.Available -> onUpdateAvailable(result.manifest)
                        DesktopUpdateResult.UpToDate ->
                            onNotice("Tubik Desktop is up to date (${DesktopVersion.NAME})")
                        is DesktopUpdateResult.Invalid ->
                            onNotice("Update check failed: ${result.reason}")
                        is DesktopUpdateResult.Failed ->
                            onNotice(
                                "Update check failed: ${result.error.message ?: "network error"}",
                            )
                    }
                }
        }
    }

    private val backup =
        DesktopBackup(
            settings = settings,
            database = database,
            io = io,
            onAppearanceChanged = onAppearanceChanged,
        )

    override fun onBackup(request: BackupRequest) {
        scope.launch {
            runCatching { backup.execute(request) }
                .onSuccess { message ->
                    if (message != DesktopBackup.CANCELLED) onNotice(message)
                }
                .onFailure { error ->
                    onNotice(error.message ?: "Backup operation failed")
                }
        }
    }

    override fun onAutoUpdateChange(enabled: Boolean) {
        updateChecker.setAutoUpdateEnabled(enabled)
    }

    fun onEffect(effect: SettingsEffect) {
        when (effect) {
            SettingsEffect.CLEAR_SEARCH_HISTORY ->
                scope.launch(io) { database().searchHistoryDao().deleteAll() }
            // Theme/accent/pure apply live via [onAppearanceChanged]; language still needs
            // relaunch.
            SettingsEffect.RESTART -> onAppearanceChanged()
            // Feed refresh reads notification prefs each cycle.
            SettingsEffect.RESCHEDULE_NOTIFICATIONS -> Unit
        }
    }

    private companion object {
        const val MATERIAL_YOU = "my"
        const val DEFAULT_GRID_COLUMNS = "4"
    }
}
