package com.github.libretube.shared.ui.dialogs

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.DialogProperties
import com.github.libretube.shared.ui.resources.Res
import com.github.libretube.shared.ui.resources.cancel
import com.github.libretube.shared.ui.resources.dialog_play_offline_body
import com.github.libretube.shared.ui.resources.dialog_play_offline_title
import com.github.libretube.shared.ui.resources.exporting
import com.github.libretube.shared.ui.resources.exportsuccess
import com.github.libretube.shared.ui.resources.okay
import com.github.libretube.shared.ui.resources.update_close
import com.github.libretube.shared.ui.resources.update_view_release_notes
import com.github.libretube.shared.ui.resources.yes
import org.jetbrains.compose.resources.stringResource

/** Whether to play the download of a video instead of streaming it. */
@Composable
fun PlayOfflineDialog(title: String, details: List<String>, onChoice: (offline: Boolean) -> Unit) =
    AlertDialog(
        { onChoice(false) },
        { TextButton({ onChoice(true) }) { Text(stringResource(Res.string.yes)) } },
        dismissButton = {
            TextButton({ onChoice(false) }) { Text(stringResource(Res.string.cancel)) }
        },
        title = { Text(stringResource(Res.string.dialog_play_offline_title)) },
        text = { PlayOfflineContent(title, details) },
    )

@Composable
internal fun PlayOfflineContent(title: String, details: List<String>) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Card(Modifier.fillMaxWidth()) {
            Column(Modifier.padding(12.dp)) {
                Text(title, fontWeight = FontWeight.Bold)
                details.forEach { Text("• $it") }
            }
        }
        Text(stringResource(Res.string.dialog_play_offline_body))
    }
}

/** A download is copied to a file, which can't be stopped. */
@Composable
fun ExportDialog(isDone: Boolean, onDismiss: () -> Unit) =
    AlertDialog(
        { if (isDone) onDismiss() },
        { if (isDone) TextButton(onDismiss) { Text(stringResource(Res.string.okay)) } },
        title = {
            Text(stringResource(if (isDone) Res.string.exportsuccess else Res.string.exporting))
        },
        text = { if (!isDone) CircularProgressIndicator() },
        properties = DialogProperties(dismissOnBackPress = false, dismissOnClickOutside = false),
    )

/**
 * What the app update shows and offers. Its text comes from the app.
 *
 * @property progress from 0 to 1, NaN while it isn't known, or null if there is no progress
 * @property actionLabel what the main button does
 * @property canAct whether the main button can be used now
 * @property hasNotes whether there are release notes to open
 */
data class UpdateState(
    val status: String,
    val details: String? = null,
    val progress: Float? = null,
    val actionLabel: String,
    val canAct: Boolean = true,
    val hasNotes: Boolean = false,
)

@Composable
fun UpdateDialog(
    title: String,
    state: UpdateState,
    onAction: () -> Unit,
    onNotes: () -> Unit,
    onDismiss: () -> Unit,
) =
    AlertDialog(
        onDismiss,
        { TextButton(onAction, enabled = state.canAct) { Text(state.actionLabel) } },
        dismissButton = {
            Column(horizontalAlignment = Alignment.End) {
                if (state.hasNotes) {
                    TextButton(onNotes) {
                        Text(stringResource(Res.string.update_view_release_notes))
                    }
                }
                TextButton(onDismiss) { Text(stringResource(Res.string.update_close)) }
            }
        },
        title = { Text(title) },
        text = { UpdateContent(state) },
    )

@Composable
internal fun UpdateContent(state: UpdateState) {
    Column(Modifier.verticalScroll(rememberScrollState()), Arrangement.spacedBy(12.dp)) {
        Text(state.status)
        state.details?.let { Text(it) }
        when (val progress = state.progress) {
            null -> Unit
            else ->
                if (progress.isNaN()) LinearProgressIndicator(Modifier.fillMaxWidth())
                else LinearProgressIndicator({ progress }, Modifier.fillMaxWidth())
        }
    }
}

/** A question, which [onConfirm] answers with yes. */
@Composable
fun QuestionDialog(
    title: String,
    text: String,
    confirm: String,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit,
) =
    AlertDialog(
        onDismiss,
        {
            TextButton(
                {
                    onDismiss()
                    onConfirm()
                },
            ) {
                Text(confirm)
            }
        },
        dismissButton = { TextButton(onDismiss) { Text(stringResource(Res.string.cancel)) } },
        title = { Text(title) },
        text = { Text(text) },
    )
