package com.github.libretube.shared.ui.settings

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import com.github.libretube.constants.PreferenceKeys
import com.github.libretube.data.backup.BackupSection
import com.github.libretube.enums.ImportFormat
import com.github.libretube.shared.ui.resources.Res
import com.github.libretube.shared.ui.resources.app_backup
import com.github.libretube.shared.ui.resources.backup
import com.github.libretube.shared.ui.resources.channel_groups
import com.github.libretube.shared.ui.resources.export_playlists
import com.github.libretube.shared.ui.resources.export_playlists_to
import com.github.libretube.shared.ui.resources.export_subscriptions
import com.github.libretube.shared.ui.resources.export_subscriptions_to
import com.github.libretube.shared.ui.resources.import_format_freetube
import com.github.libretube.shared.ui.resources.import_format_list_of_urls
import com.github.libretube.shared.ui.resources.import_format_newpipe
import com.github.libretube.shared.ui.resources.import_format_piped
import com.github.libretube.shared.ui.resources.import_format_youtube_csv
import com.github.libretube.shared.ui.resources.import_from_yt
import com.github.libretube.shared.ui.resources.import_from_yt_summary
import com.github.libretube.shared.ui.resources.import_playlists
import com.github.libretube.shared.ui.resources.import_playlists_from
import com.github.libretube.shared.ui.resources.import_subscriptions_from
import com.github.libretube.shared.ui.resources.import_watch_history
import com.github.libretube.shared.ui.resources.include_timestamp_in_filename
import com.github.libretube.shared.ui.resources.local_playlists
import com.github.libretube.shared.ui.resources.local_subscriptions
import com.github.libretube.shared.ui.resources.playlists
import com.github.libretube.shared.ui.resources.preferences
import com.github.libretube.shared.ui.resources.restore
import com.github.libretube.shared.ui.resources.search_history
import com.github.libretube.shared.ui.resources.series
import com.github.libretube.shared.ui.resources.subscriptions
import com.github.libretube.shared.ui.resources.watch_history
import com.github.libretube.shared.ui.resources.watch_positions
import com.github.libretube.shared.ui.resources.youtube
import com.github.libretube.util.ProtectedAction
import org.jetbrains.compose.resources.StringResource
import org.jetbrains.compose.resources.stringResource

enum class BackupAction(
    val formats: List<ImportFormat> = emptyList(),
    val isExport: Boolean = false,
) {
    IMPORT_SUBSCRIPTIONS(
        listOf(ImportFormat.NEWPIPE, ImportFormat.FREETUBE, ImportFormat.YOUTUBECSV),
    ),
    EXPORT_SUBSCRIPTIONS(listOf(ImportFormat.NEWPIPE, ImportFormat.FREETUBE), isExport = true),
    IMPORT_PLAYLISTS(
        listOf(
            ImportFormat.PIPED,
            ImportFormat.FREETUBE,
            ImportFormat.YOUTUBECSV,
            ImportFormat.URLSORIDS,
        ),
    ),
    EXPORT_PLAYLISTS(listOf(ImportFormat.PIPED, ImportFormat.FREETUBE), isExport = true),
    IMPORT_WATCH_HISTORY(listOf(ImportFormat.YOUTUBEJSON)),
    BACKUP,
    RESTORE,
}

/** What the user chose; the Parent PIN check has already passed. */
data class BackupRequest(
    val action: BackupAction,
    val format: ImportFormat? = null,
    val includeTimestamp: Boolean = false,
    val sections: Set<BackupSection> = emptySet(),
)

private val IncludeTimestamp =
    BooleanSetting(PreferenceKeys.INCLUDE_TIMESTAMP_IN_BACKUP_FILENAME, false)

internal fun LazyListScope.backupPage(
    safety: SafetyController,
    onAuthorized: (BackupAction) -> Unit,
) {
    for ((title, actions) in BackupSections) {
        item(title.key) { SectionTitle(stringResource(title)) }
        for (action in actions) {
            item(action.name) {
                ClickableRow(
                    stringResource(action.title),
                    Res.string.import_from_yt_summary
                        .takeIf { action == BackupAction.IMPORT_SUBSCRIPTIONS }
                        ?.let { stringResource(it) },
                    {
                        safety.runProtected(ProtectedAction.BackupOrRestore) {
                            onAuthorized(action)
                        }
                    },
                )
            }
        }
    }
}

/** Asks for what [action] needs before the host opens a file picker. */
@Composable
internal fun BackupDialog(
    action: BackupAction,
    settings: SettingsController,
    onConfirm: (BackupRequest) -> Unit,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
) {
    if (action == BackupAction.BACKUP) SectionsDialog(onConfirm, onDismiss, modifier)
    else FormatDialog(action, settings, onConfirm, onDismiss, modifier)
}

@Composable
private fun FormatDialog(
    action: BackupAction,
    settings: SettingsController,
    onConfirm: (BackupRequest) -> Unit,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
) {
    var format by remember(action) { mutableStateOf(action.formats.first()) }
    val timestamp = settings.read(IncludeTimestamp)
    FormDialog(
        stringResource(action.dialogTitle),
        { onConfirm(BackupRequest(action, format, action.isExport && timestamp)) },
        onDismiss,
        modifier,
    ) {
        Column {
            for (option in action.formats) {
                RadioOption(
                    stringResource(option.label),
                    option == format,
                    { format = option },
                )
            }
            if (action.isExport) {
                CheckOption(
                    stringResource(Res.string.include_timestamp_in_filename),
                    timestamp,
                    { settings.write(IncludeTimestamp, it) },
                )
            }
        }
    }
}

@Composable
private fun SectionsDialog(
    onConfirm: (BackupRequest) -> Unit,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
) {
    var selected by remember { mutableStateOf(BackupSection.entries.toSet()) }
    FormDialog(
        stringResource(Res.string.backup),
        { onConfirm(BackupRequest(BackupAction.BACKUP, sections = selected)) },
        onDismiss,
        modifier,
    ) {
        Column {
            for (section in BackupSection.entries) {
                CheckOption(
                    stringResource(section.label),
                    section in selected,
                    { selected = if (it) selected + section else selected - section },
                )
            }
        }
    }
}

private val BackupSections =
    listOf(
        Res.string.subscriptions to
            listOf(BackupAction.IMPORT_SUBSCRIPTIONS, BackupAction.EXPORT_SUBSCRIPTIONS),
        Res.string.playlists to
            listOf(BackupAction.IMPORT_PLAYLISTS, BackupAction.EXPORT_PLAYLISTS),
        Res.string.watch_history to listOf(BackupAction.IMPORT_WATCH_HISTORY),
        Res.string.app_backup to listOf(BackupAction.BACKUP, BackupAction.RESTORE),
    )

private val BackupAction.title: StringResource
    get() =
        when (this) {
            BackupAction.IMPORT_SUBSCRIPTIONS -> Res.string.import_from_yt
            BackupAction.EXPORT_SUBSCRIPTIONS -> Res.string.export_subscriptions
            BackupAction.IMPORT_PLAYLISTS -> Res.string.import_playlists
            BackupAction.EXPORT_PLAYLISTS -> Res.string.export_playlists
            BackupAction.IMPORT_WATCH_HISTORY -> Res.string.import_watch_history
            BackupAction.BACKUP -> Res.string.backup
            BackupAction.RESTORE -> Res.string.restore
        }

private val BackupAction.dialogTitle: StringResource
    get() =
        when (this) {
            BackupAction.IMPORT_SUBSCRIPTIONS -> Res.string.import_subscriptions_from
            BackupAction.EXPORT_SUBSCRIPTIONS -> Res.string.export_subscriptions_to
            BackupAction.IMPORT_PLAYLISTS -> Res.string.import_playlists_from
            BackupAction.EXPORT_PLAYLISTS -> Res.string.export_playlists_to
            else -> title
        }

internal val ImportFormat.label: StringResource
    get() =
        when (this) {
            ImportFormat.NEWPIPE -> Res.string.import_format_newpipe
            ImportFormat.FREETUBE -> Res.string.import_format_freetube
            ImportFormat.YOUTUBECSV -> Res.string.import_format_youtube_csv
            ImportFormat.YOUTUBEJSON -> Res.string.youtube
            ImportFormat.PIPED -> Res.string.import_format_piped
            ImportFormat.URLSORIDS -> Res.string.import_format_list_of_urls
        }

private val BackupSection.label: StringResource
    get() =
        when (this) {
            BackupSection.WATCH_HISTORY -> Res.string.watch_history
            BackupSection.WATCH_POSITIONS -> Res.string.watch_positions
            BackupSection.SEARCH_HISTORY -> Res.string.search_history
            BackupSection.LOCAL_SUBSCRIPTIONS -> Res.string.local_subscriptions
            BackupSection.SERIES -> Res.string.series
            BackupSection.LOCAL_PLAYLISTS -> Res.string.local_playlists
            BackupSection.SUBSCRIPTION_GROUPS -> Res.string.channel_groups
            BackupSection.PREFERENCES -> Res.string.preferences
        }
