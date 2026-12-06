package com.github.libretube.shared.ui.browse

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import com.github.libretube.shared.ui.resources.Res
import com.github.libretube.shared.ui.resources.cancel
import com.github.libretube.shared.ui.resources.okay
import com.github.libretube.shared.ui.theme.TubikSpacing
import org.jetbrains.compose.resources.stringResource

/** @param choice something that can be ticked; [onConfirm] is told whether it was */
@Composable
internal fun ConfirmDialog(
    title: String,
    onConfirm: (Boolean) -> Unit,
    onDismiss: () -> Unit,
    text: String? = null,
    choice: String? = null,
) {
    var isChosen by remember { mutableStateOf(false) }
    AlertDialog(
        onDismiss,
        {
            TextButton({
                onDismiss()
                onConfirm(isChosen)
            }) {
                Text(stringResource(Res.string.okay))
            }
        },
        dismissButton = { TextButton(onDismiss) { Text(stringResource(Res.string.cancel)) } },
        title = { Text(title) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(TubikSpacing.Md)) {
                text?.let { Text(it) }
                choice?.let { label ->
                    Row(
                        Modifier.fillMaxWidth().toggleable(isChosen, role = Role.Checkbox) { ticked
                            ->
                            isChosen = ticked
                        },
                        horizontalArrangement = Arrangement.spacedBy(TubikSpacing.Md),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Checkbox(isChosen, onCheckedChange = null)
                        Text(label)
                    }
                }
            }
        },
    )
}
