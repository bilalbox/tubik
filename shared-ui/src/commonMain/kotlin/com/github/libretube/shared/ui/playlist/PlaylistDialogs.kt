package com.github.libretube.shared.ui.playlist

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.SecondaryTabRow
import androidx.compose.material3.Switch
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import com.github.libretube.api.obj.Playlists
import com.github.libretube.api.obj.StreamItem
import com.github.libretube.enums.ImportFormat
import com.github.libretube.shared.ui.browse.ConfirmDialog
import com.github.libretube.shared.ui.resources.Res
import com.github.libretube.shared.ui.resources.addToPlaylist
import com.github.libretube.shared.ui.resources.areYouSure
import com.github.libretube.shared.ui.resources.cancel
import com.github.libretube.shared.ui.resources.change_playlist_description
import com.github.libretube.shared.ui.resources.clonePlaylist
import com.github.libretube.shared.ui.resources.createNewPlaylist
import com.github.libretube.shared.ui.resources.createPlaylist
import com.github.libretube.shared.ui.resources.deletePlaylist
import com.github.libretube.shared.ui.resources.emptyPlaylistDescription
import com.github.libretube.shared.ui.resources.emptyPlaylistName
import com.github.libretube.shared.ui.resources.export_playlist
import com.github.libretube.shared.ui.resources.import_temp_playlist
import com.github.libretube.shared.ui.resources.import_temp_playlist_summary
import com.github.libretube.shared.ui.resources.include_timestamp_in_filename
import com.github.libretube.shared.ui.resources.invalid_url
import com.github.libretube.shared.ui.resources.okay
import com.github.libretube.shared.ui.resources.playlistName
import com.github.libretube.shared.ui.resources.playlistUrl
import com.github.libretube.shared.ui.resources.playlist_description
import com.github.libretube.shared.ui.resources.renamePlaylist
import com.github.libretube.shared.ui.settings.label
import org.jetbrains.compose.resources.StringResource
import org.jetbrains.compose.resources.stringResource

/** A dialog about the user's playlists. */
sealed interface PlaylistDialog {
    /** @property then where to go back to once it is created */
    data class Create(val then: AddTo? = null) : PlaylistDialog

    data class Rename(val id: String, val name: String) : PlaylistDialog

    data class Describe(val id: String, val description: String) : PlaylistDialog

    data class Delete(val id: String) : PlaylistDialog

    /** @property video null for the whole queue */
    data class AddTo(val video: StreamItem?) : PlaylistDialog

    data class ImportTemporary(val name: String, val videoIds: List<String>) : PlaylistDialog

    data class Export(val id: String, val name: String) : PlaylistDialog
}

/** What a dialog asks of what shows it. */
interface PlaylistDialogHost {
    fun show(dialog: PlaylistDialog?)

    fun export(id: String, name: String, format: ImportFormat, includesTime: Boolean)

    val includesTime: Boolean
}

val PlaylistExportFormats =
    listOf(ImportFormat.PIPED, ImportFormat.FREETUBE, ImportFormat.URLSORIDS)

@Composable
fun PlaylistDialogContent(
    dialog: PlaylistDialog,
    editor: PlaylistEditor,
    host: PlaylistDialogHost,
) {
    val close = { host.show(null) }
    when (dialog) {
        is PlaylistDialog.Create -> CreateDialog(editor) { host.show(dialog.then) }
        is PlaylistDialog.Rename ->
            TextDialog(
                Res.string.renamePlaylist,
                Res.string.playlistName,
                dialog.name,
                { editor.rename(dialog.id, dialog.name, it) },
                close,
            )
        is PlaylistDialog.Describe ->
            TextDialog(
                Res.string.change_playlist_description,
                Res.string.playlist_description,
                dialog.description,
                { editor.describe(dialog.id, dialog.description, it) },
                close,
            )
        is PlaylistDialog.Delete ->
            ConfirmDialog(
                stringResource(Res.string.deletePlaylist),
                { editor.delete(dialog.id) },
                close,
                text = stringResource(Res.string.areYouSure),
            )
        is PlaylistDialog.AddTo -> AddToDialog(dialog, editor, host)
        is PlaylistDialog.ImportTemporary ->
            ConfirmDialog(
                stringResource(Res.string.import_temp_playlist),
                { editor.import(dialog.name, dialog.videoIds) },
                close,
                text =
                    stringResource(
                        Res.string.import_temp_playlist_summary,
                        dialog.name,
                        dialog.videoIds.size,
                    ),
            )
        is PlaylistDialog.Export -> ExportDialog(dialog, host)
    }
}

@Composable
private fun Buttons(
    onConfirm: () -> Unit,
    onDismiss: () -> Unit,
    confirm: StringResource = Res.string.okay,
) = Row {
    TextButton(onDismiss) { Text(stringResource(Res.string.cancel)) }
    TextButton(onConfirm) { Text(stringResource(confirm)) }
}

private val PlaylistInputError.message: StringResource
    get() =
        when (this) {
            PlaylistInputError.EMPTY_NAME -> Res.string.emptyPlaylistName
            PlaylistInputError.EMPTY_DESCRIPTION -> Res.string.emptyPlaylistDescription
            PlaylistInputError.INVALID_URL -> Res.string.invalid_url
        }

/** @param onSave why it isn't taken, or null if it is */
@Composable
private fun TextDialog(
    title: StringResource,
    hint: StringResource,
    initial: String,
    onSave: (String) -> PlaylistInputError?,
    onDismiss: () -> Unit,
) {
    var text by rememberSaveable { mutableStateOf(initial) }
    var error by rememberSaveable { mutableStateOf<PlaylistInputError?>(null) }
    AlertDialog(
        onDismiss,
        {
            Buttons(
                {
                    error = onSave(text)
                    if (error == null) onDismiss()
                },
                onDismiss,
            )
        },
        title = { Text(stringResource(title)) },
        text = { Field(text, { text = it }, hint, error) },
    )
}

@Composable
private fun Field(
    text: String,
    onChange: (String) -> Unit,
    hint: StringResource,
    error: PlaylistInputError?,
) =
    OutlinedTextField(
        text,
        onChange,
        Modifier.fillMaxWidth(),
        label = { Text(stringResource(hint)) },
        isError = error != null,
        supportingText = error?.let { { Text(stringResource(it.message)) } },
        singleLine = true,
    )

@Composable
private fun CreateDialog(editor: PlaylistEditor, onDone: () -> Unit) {
    var isClone by rememberSaveable { mutableStateOf(false) }
    var text by rememberSaveable { mutableStateOf("") }
    var error by rememberSaveable { mutableStateOf<PlaylistInputError?>(null) }
    val action = if (isClone) Res.string.clonePlaylist else Res.string.createNewPlaylist
    AlertDialog(
        onDone,
        {
            Buttons(
                {
                    error = if (isClone) editor.clone(text) else editor.create(text)
                    if (error == null) onDone()
                },
                onDone,
                action,
            )
        },
        title = { Text(stringResource(Res.string.createPlaylist)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                SecondaryTabRow(if (isClone) 1 else 0) {
                    listOf(Res.string.createNewPlaylist, Res.string.clonePlaylist).forEachIndexed {
                        index,
                        title ->
                        Tab(
                            isClone == (index == 1),
                            {
                                isClone = index == 1
                                text = ""
                                error = null
                            },
                            text = { Text(stringResource(title)) },
                        )
                    }
                }
                val hint = if (isClone) Res.string.playlistUrl else Res.string.playlistName
                Field(text, { text = it }, hint, error)
            }
        },
    )
}

@Composable
private fun AddToDialog(
    dialog: PlaylistDialog.AddTo,
    editor: PlaylistEditor,
    host: PlaylistDialogHost,
) {
    SideEffect(Unit) { editor.load() }
    val playlists = editor.playlists
    val chosen = playlists?.firstOrNull { it.id == editor.selected } ?: playlists?.firstOrNull()
    AlertDialog(
        { host.show(null) },
        {
            Row {
                TextButton({ host.show(PlaylistDialog.Create(dialog)) }) {
                    Text(stringResource(Res.string.createPlaylist))
                }
                TextButton(
                    {
                        chosen?.let { editor.add(it, dialog.video) }
                        host.show(null)
                    },
                    enabled = chosen != null,
                ) {
                    Text(stringResource(Res.string.addToPlaylist))
                }
            }
        },
        title = { Text(stringResource(Res.string.addToPlaylist)) },
        text = {
            if (playlists == null) CircularProgressIndicator()
            else PlaylistChoices(playlists, chosen) { editor.selected = it.id }
        },
    )
}

@Composable
internal fun PlaylistChoices(
    playlists: List<Playlists>,
    chosen: Playlists?,
    onChoose: (Playlists) -> Unit,
) {
    LazyColumn(Modifier.heightIn(max = 360.dp)) {
        items(playlists, { it.id.orEmpty() }) { playlist ->
            Choice(playlist.name.orEmpty(), playlist == chosen) { onChoose(playlist) }
        }
    }
}

@Composable
private fun Choice(label: String, isChosen: Boolean, onChoose: () -> Unit) {
    Row(
        Modifier.fillMaxWidth()
            .heightIn(min = 48.dp)
            .selectable(isChosen, role = Role.RadioButton, onClick = onChoose),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        RadioButton(isChosen, onClick = null)
        Text(label)
    }
}

@Composable
private fun ExportDialog(dialog: PlaylistDialog.Export, host: PlaylistDialogHost) {
    var chosen by rememberSaveable { mutableIntStateOf(0) }
    var includesTime by rememberSaveable { mutableStateOf(host.includesTime) }
    AlertDialog(
        { host.show(null) },
        {
            Buttons(
                {
                    host.show(null)
                    host.export(dialog.id, dialog.name, PlaylistExportFormats[chosen], includesTime)
                },
                { host.show(null) },
            )
        },
        title = { Text(stringResource(Res.string.export_playlist)) },
        text = {
            ExportChoices(chosen, { chosen = it }, includesTime, { includesTime = it })
        },
    )
}

@Composable
internal fun ExportChoices(
    chosen: Int,
    onChoose: (Int) -> Unit,
    includesTime: Boolean,
    onIncludeTime: (Boolean) -> Unit,
) {
    Column {
        PlaylistExportFormats.forEachIndexed { index, format ->
            Choice(stringResource(format.label), index == chosen) { onChoose(index) }
        }
        Row(
            Modifier.fillMaxWidth()
                .toggleable(includesTime, role = Role.Switch, onValueChange = onIncludeTime),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(stringResource(Res.string.include_timestamp_in_filename), Modifier.weight(1f))
            Switch(includesTime, onCheckedChange = null)
        }
    }
}
