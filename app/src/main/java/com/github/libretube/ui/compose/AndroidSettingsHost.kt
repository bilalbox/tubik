package com.github.libretube.ui.compose

import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.app.ActivityCompat
import androidx.lifecycle.lifecycleScope
import androidx.work.ExistingPeriodicWorkPolicy
import com.github.libretube.BuildConfig
import com.github.libretube.R
import com.github.libretube.constants.IntentData
import com.github.libretube.constants.PreferenceKeys
import com.github.libretube.db.DatabaseHolder
import com.github.libretube.extensions.legacyBundleOf
import com.github.libretube.helpers.LocaleHelper
import com.github.libretube.helpers.NotificationHelper
import com.github.libretube.helpers.PreferenceHelper
import com.github.libretube.shared.ui.settings.ChoiceRow
import com.github.libretube.shared.ui.settings.ColorSetting
import com.github.libretube.shared.ui.settings.Option
import com.github.libretube.shared.ui.settings.Options
import com.github.libretube.shared.ui.settings.PlatformDefaults
import com.github.libretube.shared.ui.settings.SettingsAction
import com.github.libretube.shared.ui.settings.SettingsEffect
import com.github.libretube.shared.ui.settings.SettingsHost
import com.github.libretube.ui.activities.LegacySettingsActivity
import com.github.libretube.ui.dialogs.AppUpdateDialog
import com.github.libretube.ui.dialogs.ColorPickerDialog
import com.github.libretube.ui.dialogs.ErrorDialog
import com.github.libretube.ui.dialogs.NavBarOptionsDialog
import com.github.libretube.ui.dialogs.RequireRestartDialog
import com.github.libretube.updater.AppUpdater
import com.google.android.material.color.DynamicColors
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

/** Android side of the shared Settings screens. Construct before [activity] is started. */
internal class AndroidSettingsHost(
    private val activity: AppCompatActivity,
    private val onColorPicked: (ColorSetting, Int) -> Unit,
) : SettingsHost {
    private val fragments = activity.supportFragmentManager
    private val backup = BackupActions(activity)
    private var pickingColor: ColorSetting? = null

    override var updateSummary by mutableStateOf(updateSummary(activity))
        private set

    override val showCrashLog = BuildConfig.DEBUG && PreferenceHelper.getErrorLog().isNotEmpty()
    override val showOldSettings = BuildConfig.DEBUG
    override val platformDefaults =
        PlatformDefaults(
            orientation = activity.getString(R.string.config_default_orientation_pref),
            gridColumns = activity.resources.getInteger(R.integer.grid_items).toString(),
            gridColumnsLandscape =
                activity.resources.getInteger(R.integer.grid_items_landscape).toString(),
        )

    init {
        fragments.setFragmentResultListener(
            ColorPickerDialog.COLOR_PICKER_REQUEST_KEY,
            activity,
        ) { _, result ->
            pickingColor?.let { onColorPicked(it, result.getInt(IntentData.color)) }
        }
    }

    override fun options(row: ChoiceRow): List<Option>? =
        when (row.key) {
            PreferenceKeys.LANGUAGE -> languages()
            PreferenceKeys.DEFAULT_SUBTITLE ->
                listOf(Option("", text = activity.getString(R.string.none))) +
                    LocaleHelper.getAvailableLocales()
                        .filter { it.code.isNotEmpty() }
                        .map { Option(it.code, text = it.name) }
            PreferenceKeys.ACCENT_COLOR ->
                (row.options as Options.Fixed).items.filter {
                    it.value != MATERIAL_YOU || DynamicColors.isDynamicColorAvailable()
                }
            else -> null
        }

    /** Empty when Android manages per-app languages, which opens system settings instead. */
    private fun languages(): List<Option> {
        if (LocaleHelper.isPerAppLocaleSettingSupported()) return emptyList()
        val languages =
            activity.resources.getStringArray(R.array.languageCodes).map { code ->
                val locale = LocaleHelper.getLocaleFromAndroidCode(code)
                Option(locale.toString(), text = locale.getDisplayName(locale))
            }
        return listOf(Option("sys", text = activity.getString(R.string.systemLanguage))) +
            languages.distinctBy { it.value }.sortedBy { it.text.lowercase() }
    }

    override fun onAction(row: SettingsAction) {
        val color = row.color
        when {
            color != null -> pickColor(color)
            backup.run(row.key) -> Unit
            else -> runAction(row.key)
        }
    }

    private fun runAction(key: String) {
        when (key) {
            PreferenceKeys.RESET_SETTINGS -> {
                PreferenceHelper.clearPreferences()
                ActivityCompat.recreate(activity)
            }
            PreferenceKeys.LANGUAGE ->
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU)
                    open(
                        Intent(Settings.ACTION_APP_LOCALE_SETTINGS)
                            .setData(Uri.fromParts("package", BuildConfig.APPLICATION_ID, null)),
                    )
            PreferenceKeys.CAPTION_SETTINGS -> open(Intent(Settings.ACTION_CAPTIONING_SETTINGS))
            PreferenceKeys.NAVBAR_ITEMS -> NavBarOptionsDialog().show(fragments, null)
            "app_update_check" -> showUpdateDialog()
            "crashlog" -> ErrorDialog().show(fragments, null)
            "old_settings" -> open(Intent(activity, LegacySettingsActivity::class.java))
        }
    }

    fun showUpdateDialog() =
        AppUpdateDialog(activity, fragments, activity.lifecycleScope, ::refresh).show()

    fun refresh() {
        updateSummary = updateSummary(activity)
    }

    override fun onAutoUpdateChange(enabled: Boolean) =
        AppUpdater.getInstance(activity).setAutoUpdateEnabled(enabled)

    fun onEffect(effect: SettingsEffect) {
        when (effect) {
            SettingsEffect.RESTART -> RequireRestartDialog().show(fragments, null)
            SettingsEffect.RESCHEDULE_NOTIFICATIONS ->
                NotificationHelper.enqueueWork(activity, ExistingPeriodicWorkPolicy.UPDATE)
            SettingsEffect.CLEAR_SEARCH_HISTORY ->
                activity.lifecycleScope.launch(Dispatchers.IO) {
                    DatabaseHolder.Database.searchHistoryDao().deleteAll()
                }
        }
    }

    private fun pickColor(setting: ColorSetting) {
        pickingColor = setting
        val current = setting.read(PreferenceHelper.settingsStore)
        ColorPickerDialog()
            .apply { arguments = legacyBundleOf(IntentData.color to current) }
            .show(fragments, null)
    }

    private fun open(intent: Intent) {
        runCatching { activity.startActivity(intent) }
            .onFailure { Toast.makeText(activity, R.string.error, Toast.LENGTH_SHORT).show() }
    }

    private companion object {
        const val MATERIAL_YOU = "my"
    }
}
