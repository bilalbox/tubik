package com.github.libretube.shared.ui.pin

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import com.github.libretube.shared.ui.resources.Res
import com.github.libretube.shared.ui.resources.cancel
import com.github.libretube.shared.ui.resources.change_parent_pin_title
import com.github.libretube.shared.ui.resources.confirm_parent_pin_hint
import com.github.libretube.shared.ui.resources.current_parent_pin_hint
import com.github.libretube.shared.ui.resources.enter_parent_pin_title
import com.github.libretube.shared.ui.resources.new_parent_pin_hint
import com.github.libretube.shared.ui.resources.okay
import com.github.libretube.shared.ui.resources.parent_pin_empty
import com.github.libretube.shared.ui.resources.parent_pin_hint
import com.github.libretube.shared.ui.resources.parent_pin_incorrect
import com.github.libretube.shared.ui.resources.parent_pin_locked_out
import com.github.libretube.shared.ui.resources.parent_pin_mismatch
import com.github.libretube.shared.ui.resources.set_parent_pin_message
import com.github.libretube.shared.ui.resources.set_parent_pin_title
import org.jetbrains.compose.resources.StringResource
import org.jetbrains.compose.resources.pluralStringResource
import org.jetbrains.compose.resources.stringResource

/** Shows the Parent PIN dialog while [controller] has one open. */
@Composable
fun ParentPinDialog(controller: ParentPinController, modifier: Modifier = Modifier) {
    val state = controller.state ?: return
    ParentPinDialogContent(state, controller::submit, controller::dismiss, modifier)
}

@Composable
internal fun ParentPinDialogContent(
    state: PinDialogState,
    onSubmit: (current: String, new: String, confirm: String) -> Unit,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
) {
    // Plain remember: a PIN must never be written to saved instance state.
    val input = remember(state.mode) { PinInput() }
    AlertDialog(
        onDismissRequest = onDismiss,
        modifier = modifier,
        title = { Text(stringResource(state.mode.title)) },
        text = { PinForm(state, input) },
        confirmButton = {
            TextButton({ onSubmit(input.current, input.new, input.confirm) }) {
                Text(stringResource(Res.string.okay))
            }
        },
        dismissButton = {
            TextButton(onDismiss) { Text(stringResource(Res.string.cancel)) }
        },
    )
}

internal class PinInput {
    var current by mutableStateOf("")
    var new by mutableStateOf("")
    var confirm by mutableStateOf("")
}

@Composable
internal fun PinForm(state: PinDialogState, input: PinInput, modifier: Modifier = Modifier) {
    val error = state.error?.let { errorText(it) }
    Column(
        modifier.verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        if (state.mode == PinDialogMode.SETUP) {
            Text(stringResource(Res.string.set_parent_pin_message))
        }
        if (state.mode != PinDialogMode.SETUP) {
            val hint =
                if (state.mode == PinDialogMode.VERIFY) Res.string.parent_pin_hint
                else Res.string.current_parent_pin_hint
            PinField(input.current, { input.current = it }, hint, error != null)
        }
        if (state.mode != PinDialogMode.VERIFY) {
            val hint =
                if (state.mode == PinDialogMode.SETUP) Res.string.parent_pin_hint
                else Res.string.new_parent_pin_hint
            PinField(input.new, { input.new = it }, hint, error != null)
            val confirmHint = Res.string.confirm_parent_pin_hint
            PinField(input.confirm, { input.confirm = it }, confirmHint, error != null)
        }
        if (error != null) Text(error, color = MaterialTheme.colorScheme.error)
    }
}

private val PinDialogMode.title: StringResource
    get() =
        when (this) {
            PinDialogMode.VERIFY -> Res.string.enter_parent_pin_title
            PinDialogMode.SETUP -> Res.string.set_parent_pin_title
            PinDialogMode.CHANGE -> Res.string.change_parent_pin_title
        }

@Composable
private fun errorText(error: PinError): String =
    when (error) {
        PinError.Empty -> stringResource(Res.string.parent_pin_empty)
        PinError.Mismatch -> stringResource(Res.string.parent_pin_mismatch)
        PinError.Incorrect -> stringResource(Res.string.parent_pin_incorrect)
        is PinError.LockedOut ->
            pluralStringResource(
                Res.plurals.parent_pin_locked_out,
                error.seconds.coerceAtMost(Int.MAX_VALUE.toLong()).toInt(),
                error.seconds,
            )
    }

@Composable
private fun PinField(
    value: String,
    onValueChange: (String) -> Unit,
    hint: StringResource,
    isError: Boolean,
    modifier: Modifier = Modifier,
) {
    OutlinedTextField(
        value,
        onValueChange,
        modifier,
        label = { Text(stringResource(hint)) },
        isError = isError,
        singleLine = true,
        visualTransformation = PasswordVisualTransformation(),
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword),
    )
}
