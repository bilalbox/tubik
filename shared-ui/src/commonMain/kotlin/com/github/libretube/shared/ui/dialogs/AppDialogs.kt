package com.github.libretube.shared.ui.dialogs

import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.AnnotatedString
import com.github.libretube.shared.ui.browse.ConfirmDialog
import com.github.libretube.shared.ui.resources.Res
import com.github.libretube.shared.ui.resources.copy_tooltip
import com.github.libretube.shared.ui.resources.error_occurred
import com.github.libretube.shared.ui.resources.okay
import com.github.libretube.shared.ui.resources.require_restart
import com.github.libretube.shared.ui.resources.require_restart_message
import org.jetbrains.compose.resources.stringResource

/** Some settings only take effect once the app is started again. */
@Composable
fun RestartDialog(onRestart: () -> Unit, onDismiss: () -> Unit) =
    ConfirmDialog(
        stringResource(Res.string.require_restart),
        { onRestart() },
        onDismiss,
        text = stringResource(Res.string.require_restart_message),
    )

/** What went wrong the last time. */
@Composable
fun ErrorLogDialog(log: String, onCopy: () -> Unit, onDismiss: () -> Unit) =
    TextDialog(
        AnnotatedString(log),
        onDismiss,
        title = stringResource(Res.string.error_occurred),
        onCopy = onCopy,
    )

/** @param onCopy null if there is nothing to copy */
@Composable
internal fun TextDialog(
    text: AnnotatedString,
    onDismiss: () -> Unit,
    title: String? = null,
    onCopy: (() -> Unit)? = null,
) {
    AlertDialog(
        onDismiss,
        { TextButton(onDismiss) { Text(stringResource(Res.string.okay)) } },
        dismissButton =
            onCopy?.let {
                {
                    TextButton(
                        {
                            it()
                            onDismiss()
                        },
                    ) {
                        Text(stringResource(Res.string.copy_tooltip))
                    }
                }
            },
        title = title?.let { { Text(it) } },
        text = { Text(text, Modifier.verticalScroll(rememberScrollState())) },
    )
}
