package com.github.libretube.shared.ui.settings

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.VerticalDivider
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.PointerIcon
import androidx.compose.ui.input.pointer.pointerHoverIcon
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.github.libretube.constants.PreferenceKeys
import com.github.libretube.domain.settings.SettingValue
import com.github.libretube.shared.ui.pin.ParentPinController
import com.github.libretube.shared.ui.pin.ParentPinDialog
import com.github.libretube.shared.ui.resources.Res
import com.github.libretube.shared.ui.resources.app_name
import com.github.libretube.shared.ui.resources.appearance
import com.github.libretube.shared.ui.resources.audio_video
import com.github.libretube.shared.ui.resources.backup_restore
import com.github.libretube.shared.ui.resources.channel_rules
import com.github.libretube.shared.ui.resources.general
import com.github.libretube.shared.ui.resources.history
import com.github.libretube.shared.ui.resources.ic_arrow_back
import com.github.libretube.shared.ui.resources.navigate_back
import com.github.libretube.shared.ui.resources.notifications
import com.github.libretube.shared.ui.resources.player
import com.github.libretube.shared.ui.resources.reset
import com.github.libretube.shared.ui.resources.reset_message
import com.github.libretube.shared.ui.resources.settings
import com.github.libretube.shared.ui.theme.MaxContentWidth
import com.github.libretube.util.ProtectedAction
import org.jetbrains.compose.resources.StringResource
import org.jetbrains.compose.resources.painterResource
import org.jetbrains.compose.resources.stringResource

private val TwoPaneWidth = 840.dp
private val CategoryRailWidth = 260.dp
private val CategoryShape = RoundedCornerShape(10.dp)

enum class SettingsDestination {
    MAIN,
    GENERAL,
    HISTORY,
    APPEARANCE,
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

    /** Whether the platform can pin the screen to the app; desktop can't (ADR-0006). */
    val supportsScreenPin: Boolean
        get() = true

    /** The settings this app honours; the others aren't shown. */
    val supportedSettings: Set<SettingValue<*>>

    /** Action rows this app can run. */
    fun canRun(action: SettingsAction): Boolean = true

    /** Options for rows that depend on the device, or null to use the row's own. */
    fun options(row: ChoiceRow): List<Option>?

    /** Runs an action row or picker. Parent PIN checks have already passed. */
    fun onAction(row: SettingsAction)

    /** Opens the file picker for a backup, import or export. */
    fun onBackup(request: BackupRequest)

    fun onAutoUpdateChange(enabled: Boolean)
}

data class SettingsAction(val key: String)

class SettingsControllers(
    val settings: SettingsController,
    val safety: SafetyController,
    val channelRules: ChannelRulesController,
    val pin: ParentPinController,
)

@Composable
@Suppress("LongParameterList") // SettingsScreen keeps optional twoPane/onClose flags for desktop.
fun SettingsScreen(
    destination: SettingsDestination,
    controllers: SettingsControllers,
    host: SettingsHost,
    onNavigate: (SettingsDestination) -> Unit,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
    twoPane: Boolean = false,
    onClose: () -> Unit = onBack,
) {
    var editing by remember(destination) { mutableStateOf<SettingsRow?>(null) }
    var confirmReset by remember(destination) { mutableStateOf(false) }
    var backup by remember(destination) { mutableStateOf<BackupAction?>(null) }
    val open: (SettingsRow) -> Unit = { row ->
        when {
            row.key == PreferenceKeys.RESET_SETTINGS -> confirmReset = true
            row is ActionRow -> host.onAction(SettingsAction(row.key))
            // Languages are managed by the system when the host offers no choice.
            row is ChoiceRow && optionsOf(host, row).isEmpty() ->
                host.onAction(SettingsAction(row.key))
            else -> editing = row
        }
    }
    val startBackup: (BackupAction) -> Unit = {
        if (it == BackupAction.RESTORE) host.onBackup(BackupRequest(it)) else backup = it
    }
    BoxWithConstraints(modifier) {
        if (twoPane && maxWidth >= TwoPaneWidth) {
            TwoPaneSettingsScaffold(
                destination,
                controllers,
                host,
                onNavigate,
                onClose,
                open,
                startBackup,
            )
        } else {
            SettingsScaffold(
                destination,
                controllers,
                host,
                onNavigate,
                onBack,
                open,
                startBackup,
            )
        }
    }

    SettingsDialogs(
        editing = editing,
        confirmReset = confirmReset,
        backup = backup,
        controllers = controllers,
        host = host,
        onDismissEditing = { editing = null },
        onDismissReset = { confirmReset = false },
        onDismissBackup = { backup = null },
    )
}

@Composable
@Suppress("LongParameterList")
private fun SettingsDialogs(
    editing: SettingsRow?,
    confirmReset: Boolean,
    backup: BackupAction?,
    controllers: SettingsControllers,
    host: SettingsHost,
    onDismissEditing: () -> Unit,
    onDismissReset: () -> Unit,
    onDismissBackup: () -> Unit,
) {
    editing?.let { row ->
        SettingEditor(row, controllers.settings, { optionsOf(host, it) }, onDismissEditing)
    }
    if (confirmReset) {
        ConfirmDialog(
            stringResource(Res.string.reset),
            stringResource(Res.string.reset_message),
            {
                onDismissReset()
                controllers.safety.runProtected(ProtectedAction.ResetSettings) {
                    host.onAction(SettingsAction(PreferenceKeys.RESET_SETTINGS))
                }
            },
            onDismissReset,
        )
    }
    backup?.let { action ->
        BackupDialog(
            action,
            controllers.settings,
            {
                onDismissBackup()
                host.onBackup(it)
            },
            onDismissBackup,
        )
    }
    ParentPinDialog(controllers.pin)
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun SettingsTopBar(title: StringResource, onBack: () -> Unit) {
    TopAppBar(
        title = { Text(stringResource(title)) },
        navigationIcon = {
            IconButton(onBack) {
                Icon(
                    painterResource(Res.drawable.ic_arrow_back),
                    stringResource(Res.string.navigate_back),
                )
            }
        },
        colors =
            TopAppBarDefaults.topAppBarColors(
                containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
            ),
    )
}

@Composable
@Suppress("LongParameterList")
private fun TwoPaneSettingsScaffold(
    destination: SettingsDestination,
    controllers: SettingsControllers,
    host: SettingsHost,
    onNavigate: (SettingsDestination) -> Unit,
    onClose: () -> Unit,
    onOpen: (SettingsRow) -> Unit,
    onBackup: (BackupAction) -> Unit,
) {
    Scaffold(topBar = { SettingsTopBar(Res.string.settings, onClose) }) { padding ->
        Row(Modifier.fillMaxSize().padding(padding)) {
            SettingsCategoryRail(destination, onNavigate)
            VerticalDivider(color = MaterialTheme.colorScheme.outlineVariant)
            Box(Modifier.weight(1f).fillMaxHeight(), contentAlignment = Alignment.TopCenter) {
                key(destination) {
                    LazyColumn(
                        Modifier.widthIn(max = MaxContentWidth).fillMaxHeight(),
                        contentPadding = PaddingValues(vertical = 8.dp),
                    ) {
                        detailRows(destination, controllers, host, onOpen, onBackup)
                    }
                }
            }
        }
    }
}

@Composable
private fun SettingsCategoryRail(
    selectedDestination: SettingsDestination,
    onNavigate: (SettingsDestination) -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    Column(
        Modifier.width(CategoryRailWidth)
            .fillMaxHeight()
            .background(colors.surfaceContainerLow)
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 10.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        SettingsCategories.forEach { (dest, title) ->
            val isSelected = dest == selectedDestination
            Surface(
                Modifier.fillMaxWidth()
                    .clip(CategoryShape)
                    .pointerHoverIcon(PointerIcon.Hand)
                    .clickable(role = Role.Tab) { onNavigate(dest) }
                    .semantics { selected = isSelected },
                shape = CategoryShape,
                color = if (isSelected) colors.secondaryContainer else Color.Transparent,
                contentColor =
                    if (isSelected) colors.onSecondaryContainer else colors.onSurfaceVariant,
            ) {
                Text(
                    stringResource(title),
                    Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    style = MaterialTheme.typography.labelLarge,
                )
            }
        }
    }
}

private fun LazyListScope.detailRows(
    destination: SettingsDestination,
    controllers: SettingsControllers,
    host: SettingsHost,
    onOpen: (SettingsRow) -> Unit,
    onBackup: (BackupAction) -> Unit,
) {
    val page = pageOf(destination, host)
    when {
        page != null -> settingsPage(page, controllers.settings, { optionsOf(host, it) }, onOpen)
        destination == SettingsDestination.BACKUP -> backupPage(controllers.safety, onBackup)
        destination == SettingsDestination.CHANNEL_RULES ->
            channelRules(
                controllers.channelRules,
                controllers.safety.policy.musicRemovalEnabled,
            )
        else -> safetyAndUpdateRows(controllers, host)
    }
}

private val SettingsCategories =
    listOf(
        SettingsDestination.MAIN to Res.string.app_name,
        SettingsDestination.CHANNEL_RULES to Res.string.channel_rules,
        SettingsDestination.GENERAL to Res.string.general,
        SettingsDestination.HISTORY to Res.string.history,
        SettingsDestination.APPEARANCE to Res.string.appearance,
        SettingsDestination.PLAYER to Res.string.player,
        SettingsDestination.AUDIO_VIDEO to Res.string.audio_video,
        SettingsDestination.NOTIFICATIONS to Res.string.notifications,
        SettingsDestination.BACKUP to Res.string.backup_restore,
    )

@Composable
@Suppress("LongParameterList")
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
    val page = remember(destination, host.platformDefaults) { pageOf(destination, host) }

    Scaffold(
        modifier,
        topBar = { SettingsTopBar(titleOf(destination, page), onBack) },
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

private fun pageOf(destination: SettingsDestination, host: SettingsHost): SettingsPage? =
    allRowsOf(destination, host.platformDefaults)?.supportedBy(host)

private fun allRowsOf(destination: SettingsDestination, platform: PlatformDefaults) =
    when (destination) {
        SettingsDestination.GENERAL -> generalPage(platform)
        SettingsDestination.HISTORY -> historyPage()
        SettingsDestination.APPEARANCE -> appearancePage(platform)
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
