package com.github.libretube.shared.ui.settings

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import com.github.libretube.constants.PreferenceKeys
import com.github.libretube.shared.ui.pin.ParentPinController
import com.github.libretube.shared.ui.pin.ParentPinDialog
import com.github.libretube.shared.ui.resources.Res
import com.github.libretube.shared.ui.resources.backup_restore
import com.github.libretube.shared.ui.resources.channel_rules
import com.github.libretube.shared.ui.resources.navigate_back
import com.github.libretube.shared.ui.resources.reset
import com.github.libretube.shared.ui.resources.reset_message
import com.github.libretube.shared.ui.resources.settings
import com.github.libretube.shared.ui.theme.MaxContentWidth
import com.github.libretube.util.ProtectedAction
import org.jetbrains.compose.resources.StringResource
import org.jetbrains.compose.resources.stringResource

enum class SettingsDestination {
    MAIN,
    GENERAL,
    HISTORY,
    APPEARANCE,
    SPONSORBLOCK,
    PLAYER,
    AUDIO_VIDEO,
    NOTIFICATIONS,
    BACKUP,
    CHANNEL_RULES,
}

/** Host-owned parts of Settings that need platform APIs. */
interface SettingsHost {
    val updateSummary: String
    val showCrashLog: Boolean
    val platformDefaults: PlatformDefaults

    /** Options for rows that depend on the device, or null to use the row's own. */
    fun options(row: ChoiceRow): List<Option>?

    /** Runs an action row or picker. Parent PIN checks have already passed. */
    fun onAction(row: SettingsAction)

    /** Opens the file picker for a backup, import or export. */
    fun onBackup(request: BackupRequest)

    fun onAutoUpdateChange(enabled: Boolean)
}

/** [key] of the row; [color] is set for color rows. */
data class SettingsAction(val key: String, val color: ColorSetting? = null)

class SettingsControllers(
    val settings: SettingsController,
    val safety: SafetyController,
    val channelRules: ChannelRulesController,
    val pin: ParentPinController,
)

@Composable
fun SettingsScreen(
    destination: SettingsDestination,
    controllers: SettingsControllers,
    host: SettingsHost,
    onNavigate: (SettingsDestination) -> Unit,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
) {
    var editing by remember(destination) { mutableStateOf<SettingsRow?>(null) }
    var confirmReset by remember(destination) { mutableStateOf(false) }
    var backup by remember(destination) { mutableStateOf<BackupAction?>(null) }
    val open: (SettingsRow) -> Unit = { row ->
        when {
            row.key == PreferenceKeys.RESET_SETTINGS -> confirmReset = true
            row is ActionRow -> host.onAction(SettingsAction(row.key))
            row is ColorRow -> host.onAction(SettingsAction(row.key, row.setting))
            // Languages are managed by the system when the host offers no choice.
            row is ChoiceRow && optionsOf(host, row).isEmpty() ->
                host.onAction(SettingsAction(row.key))
            else -> editing = row
        }
    }
    SettingsScaffold(
        destination,
        controllers,
        host,
        onNavigate,
        onBack,
        open,
        { if (it == BackupAction.RESTORE) host.onBackup(BackupRequest(it)) else backup = it },
        modifier,
    )

    editing?.let { row ->
        SettingEditor(row, controllers.settings, { optionsOf(host, it) }, { editing = null })
    }
    if (confirmReset) {
        ConfirmDialog(
            stringResource(Res.string.reset),
            stringResource(Res.string.reset_message),
            {
                confirmReset = false
                controllers.safety.runProtected(ProtectedAction.ResetSettings) {
                    host.onAction(SettingsAction(PreferenceKeys.RESET_SETTINGS))
                }
            },
            { confirmReset = false },
        )
    }
    backup?.let { action ->
        BackupDialog(
            action,
            controllers.settings,
            {
                backup = null
                host.onBackup(it)
            },
            { backup = null },
        )
    }
    ParentPinDialog(controllers.pin)
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun SettingsScaffold(
    destination: SettingsDestination,
    controllers: SettingsControllers,
    host: SettingsHost,
    onNavigate: (SettingsDestination) -> Unit,
    onBack: () -> Unit,
    onOpen: (SettingsRow) -> Unit,
    onBackup: (BackupAction) -> Unit,
    modifier: Modifier = Modifier,
) {
    val page = pageOf(destination, host.platformDefaults)

    Scaffold(
        modifier,
        topBar = {
            TopAppBar(
                title = { Text(stringResource(titleOf(destination, page))) },
                navigationIcon = {
                    val back = stringResource(Res.string.navigate_back)
                    TextButton(onBack, Modifier.semantics { contentDescription = back }) {
                        Text("←", style = MaterialTheme.typography.headlineSmall)
                    }
                },
            )
        },
    ) { padding ->
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
            // A fresh list per destination, so a new page never opens half scrolled.
            key(destination) {
                LazyColumn(
                    Modifier.widthIn(max = MaxContentWidth),
                    contentPadding = padding,
                ) {
                    when {
                        page != null ->
                            settingsPage(
                                page,
                                controllers.settings,
                                { optionsOf(host, it) },
                                onOpen,
                            )
                        destination == SettingsDestination.BACKUP ->
                            backupPage(controllers.safety, onBackup)
                        destination == SettingsDestination.CHANNEL_RULES ->
                            channelRules(
                                controllers.channelRules,
                                controllers.safety.policy.musicRemovalEnabled,
                            )
                        else -> mainPage(controllers, host, onNavigate)
                    }
                }
            }
        }
    }
}

private fun optionsOf(host: SettingsHost, row: ChoiceRow): List<Option> =
    host.options(row) ?: (row.options as? Options.Fixed)?.items.orEmpty()

private fun pageOf(destination: SettingsDestination, platform: PlatformDefaults): SettingsPage? =
    when (destination) {
        SettingsDestination.GENERAL -> generalPage(platform)
        SettingsDestination.HISTORY -> historyPage()
        SettingsDestination.APPEARANCE -> appearancePage(platform)
        SettingsDestination.SPONSORBLOCK -> sponsorBlockPage()
        SettingsDestination.PLAYER -> playerPage()
        SettingsDestination.AUDIO_VIDEO -> audioVideoPage()
        SettingsDestination.NOTIFICATIONS -> notificationsPage()
        SettingsDestination.MAIN,
        SettingsDestination.BACKUP,
        SettingsDestination.CHANNEL_RULES -> null
    }

private fun titleOf(destination: SettingsDestination, page: SettingsPage?): StringResource =
    page?.title
        ?: when (destination) {
            SettingsDestination.BACKUP -> Res.string.backup_restore
            SettingsDestination.CHANNEL_RULES -> Res.string.channel_rules
            else -> Res.string.settings
        }
