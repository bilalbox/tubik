package com.github.libretube.shared.ui.dialogs

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExposedDropdownMenu
import androidx.compose.material3.ExposedDropdownMenuAnchorType
import androidx.compose.material3.ExposedDropdownMenuBox
import androidx.compose.material3.ExposedDropdownMenuDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.toMutableStateList
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.github.libretube.shared.ui.resources.Res
import com.github.libretube.shared.ui.resources.already_downloaded
import com.github.libretube.shared.ui.resources.cancel
import org.jetbrains.compose.resources.stringResource

/**
 * Lets the user choose from [fields], which are null while they are loaded.
 *
 * @param onConfirm with the chosen positions, in the order of [fields]
 */
@Composable
fun ChoicesDialog(
    title: String,
    heading: String?,
    fields: List<ChoiceField>?,
    confirm: String,
    onConfirm: (List<Int>) -> Unit,
    onDismiss: () -> Unit,
    isDownloaded: Boolean = false,
    note: String? = null,
) {
    val chosen = remember(fields) { fields?.map { it.selected }?.toMutableStateList() }
    AlertDialog(
        onDismiss,
        {
            TextButton({ chosen?.let { onConfirm(it.toList()) } }, enabled = chosen != null) {
                Text(confirm)
            }
        },
        dismissButton = { TextButton(onDismiss) { Text(stringResource(Res.string.cancel)) } },
        title = { Text(title) },
        text = {
            ChoicesContent(heading, isDownloaded, fields, chosen, note = note) { field, option ->
                chosen?.set(field, option)
            }
        },
    )
}

@Composable
internal fun ChoicesContent(
    heading: String?,
    isDownloaded: Boolean,
    fields: List<ChoiceField>?,
    chosen: List<Int>?,
    note: String? = null,
    onChoose: (field: Int, option: Int) -> Unit,
) {
    Column(Modifier.verticalScroll(rememberScrollState()), Arrangement.spacedBy(12.dp)) {
        heading?.let { Text(it, fontWeight = FontWeight.Bold) }
        note?.let { Text(it) }
        if (isDownloaded) DownloadedNotice()
        if (fields == null || chosen == null) {
            CircularProgressIndicator()
        } else {
            fields.forEachIndexed { index, field ->
                ChoiceMenu(field, chosen[index]) { onChoose(index, it) }
            }
        }
    }
}

@Composable
private fun DownloadedNotice() {
    Card(
        colors =
            CardDefaults.cardColors(
                containerColor = MaterialTheme.colorScheme.errorContainer,
                contentColor = MaterialTheme.colorScheme.onErrorContainer,
            ),
    ) {
        Text(
            stringResource(Res.string.already_downloaded),
            Modifier.fillMaxWidth().padding(12.dp),
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun ChoiceMenu(field: ChoiceField, chosen: Int, onChoose: (Int) -> Unit) {
    var isOpen by remember { mutableStateOf(false) }
    ExposedDropdownMenuBox(isOpen, { isOpen = it }) {
        OutlinedTextField(
            field.options.getOrElse(chosen) { "" },
            {},
            Modifier.fillMaxWidth().menuAnchor(ExposedDropdownMenuAnchorType.PrimaryNotEditable),
            readOnly = true,
            label = { Text(field.label) },
            trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(isOpen) },
            singleLine = true,
        )
        ExposedDropdownMenu(isOpen, { isOpen = false }) {
            field.options.forEachIndexed { index, option ->
                DropdownMenuItem(
                    { Text(option) },
                    {
                        onChoose(index)
                        isOpen = false
                    },
                )
            }
        }
    }
}
