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
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.VerticalDivider
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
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
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.github.libretube.constants.PreferenceKeys
import com.github.libretube.domain.settings.SettingValue
import com.github.libretube.shared.ui.about.AboutHost
import com.github.libretube.shared.ui.about.AboutScreen
import com.github.libretube.shared.ui.pin.ParentPinController
import com.github.libretube.shared.ui.resources.Res
import com.github.libretube.shared.ui.resources.about
import com.github.libretube.shared.ui.resources.app_updates
import com.github.libretube.shared.ui.resources.appearance
import com.github.libretube.shared.ui.resources.audio_video
import com.github.libretube.shared.ui.resources.backup_restore
import com.github.libretube.shared.ui.resources.channel_rules
import com.github.libretube.shared.ui.resources.general
import com.github.libretube.shared.ui.resources.history
import com.github.libretube.shared.ui.resources.ic_bell
import com.github.libretube.shared.ui.resources.ic_brightness
import com.github.libretube.shared.ui.resources.ic_history
import com.github.libretube.shared.ui.resources.ic_info
import com.github.libretube.shared.ui.resources.ic_locked
import com.github.libretube.shared.ui.resources.ic_play
import com.github.libretube.shared.ui.resources.ic_region
import com.github.libretube.shared.ui.resources.ic_restart
import com.github.libretube.shared.ui.resources.ic_save
import com.github.libretube.shared.ui.resources.ic_volume_up
import com.github.libretube.shared.ui.resources.notifications
import com.github.libretube.shared.ui.resources.player
import com.github.libretube.shared.ui.resources.reset
import com.github.libretube.shared.ui.resources.reset_message
import com.github.libretube.shared.ui.resources.safety
import com.github.libretube.shared.ui.resources.settings
import com.github.libretube.shared.ui.theme.MaxContentWidth
import com.github.libretube.util.ProtectedAction
import org.jetbrains.compose.resources.DrawableResource
import org.jetbrains.compose.resources.StringResource
import org.jetbrains.compose.resources.painterResource
import org.jetbrains.compose.resources.stringResource

private val TwoPaneWidth = 840.dp
private val CategoryRailWidth = 260.dp
private val CategoryShape = RoundedCornerShape(10.dp)

enum class SettingsDestination(internal val title: StringResource) {
    MAIN(Res.string.settings),
    SAFETY(Res.string.safety),
    CHANNEL_RULES(Res.string.channel_rules),
    GENERAL(Res.string.general),
    APPEARANCE(Res.string.appearance),
    PLAYER(Res.string.player),
    AUDIO_VIDEO(Res.string.audio_video),
    HISTORY(Res.string.history),
    NOTIFICATIONS(Res.string.notifications),
    BACKUP(Res.string.backup_restore),
    UPDATES(Res.string.app_updates),
    ABOUT(Res.string.about),
}

/**
 * @property open shows a page that Back leads out of again
 * @property switch shows a page in place of the one that is shown
 */
class SettingsNavigation(
    val open: (SettingsDestination) -> Unit,
    val switch: (SettingsDestination) -> Unit,
)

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

    /** Lets the user install the update that a notification was about. */
    fun offerUpdate() = onAction(SettingsAction(UPDATE_CHECK))

    /** The Settings are shown again. */
    fun refresh() = Unit

    companion object {
        const val UPDATE_CHECK = "app_update_check"
    }
}

data class SettingsAction(val key: String)

class SettingsControllers(
    val settings: SettingsController,
    val safety: SafetyController,
    val channelRules: ChannelRulesController,
    val pin: ParentPinController,
)

/** A page of the Settings; wide windows show all pages next to it. */
@Composable
@Suppress("LongParameterList") // what the platform supplies, and where it is shown
fun SettingsScreen(
    destination: SettingsDestination,
    controllers: SettingsControllers,
    host: SettingsHost,
    about: AboutHost,
    navigation: SettingsNavigation,
    modifier: Modifier = Modifier,
    listState: LazyListState = rememberLazyListState(),
    bottomPadding: Dp = 0.dp,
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
    BoxWithConstraints(modifier.fillMaxSize()) {
        val hasTwoPanes = maxWidth >= TwoPaneWidth
        // next to the list of all pages, the first page would only repeat it
        val isMain = destination == SettingsDestination.MAIN
        val shown = if (hasTwoPanes && isMain) SettingsDestination.SAFETY else destination
        val page = remember(shown, host.platformDefaults) { pageOf(shown, host) }
        Row {
            if (hasTwoPanes) {
                SettingsCategoryRail(shown, navigation.switch)
                VerticalDivider(color = MaterialTheme.colorScheme.outlineVariant)
            }
            Box(Modifier.weight(1f).fillMaxHeight(), Alignment.TopCenter) {
                if (shown == SettingsDestination.ABOUT) {
                    AboutScreen(about, bottomPadding = bottomPadding)
                } else {
                    LazyColumn(
                        Modifier.widthIn(max = MaxContentWidth).fillMaxHeight(),
                        listState,
                        PaddingValues(top = 8.dp, bottom = bottomPadding + 16.dp),
                    ) {
                        if (page != null) {
                            settingsPage(page, controllers.settings, { optionsOf(host, it) }, open)
                        } else {
                            ownRows(shown, controllers, host, navigation.open, startBackup)
                        }
                    }
                }
            }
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
        SettingsCategories.forEach { dest ->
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
                Row(
                    Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                    Arrangement.spacedBy(12.dp),
                    Alignment.CenterVertically,
                ) {
                    dest.icon?.let {
                        Icon(painterResource(it), contentDescription = null, Modifier.size(20.dp))
                    }
                    Text(
                        stringResource(dest.title),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        style = MaterialTheme.typography.labelLarge,
                    )
                }
            }
        }
    }
}

/** The pages that aren't a list of stored settings. */
private fun LazyListScope.ownRows(
    destination: SettingsDestination,
    controllers: SettingsControllers,
    host: SettingsHost,
    onOpen: (SettingsDestination) -> Unit,
    onBackup: (BackupAction) -> Unit,
) {
    when (destination) {
        SettingsDestination.SAFETY -> safetyPage(controllers, host.supportsScreenPin, onOpen)
        SettingsDestination.UPDATES -> updatesPage(controllers.settings, host)
        SettingsDestination.BACKUP -> backupPage(controllers.safety, onBackup)
        SettingsDestination.CHANNEL_RULES ->
            channelRules(controllers.channelRules, controllers.safety.policy.musicRemovalEnabled)
        else -> mainPage(controllers, host, onOpen)
    }
}

/** The Channel rules are reached from the Safety. */
internal val SettingsCategories =
    SettingsDestination.entries - SettingsDestination.MAIN - SettingsDestination.CHANNEL_RULES

internal val SettingsDestination.icon: DrawableResource?
    get() =
        when (this) {
            SettingsDestination.SAFETY -> Res.drawable.ic_locked
            SettingsDestination.GENERAL -> Res.drawable.ic_region
            SettingsDestination.APPEARANCE -> Res.drawable.ic_brightness
            SettingsDestination.PLAYER -> Res.drawable.ic_play
            SettingsDestination.AUDIO_VIDEO -> Res.drawable.ic_volume_up
            SettingsDestination.HISTORY -> Res.drawable.ic_history
            SettingsDestination.NOTIFICATIONS -> Res.drawable.ic_bell
            SettingsDestination.BACKUP -> Res.drawable.ic_save
            SettingsDestination.UPDATES -> Res.drawable.ic_restart
            SettingsDestination.ABOUT -> Res.drawable.ic_info
            SettingsDestination.MAIN,
            SettingsDestination.CHANNEL_RULES -> null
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
        else -> null
    }
