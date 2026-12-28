package com.github.libretube.shared.ui.settings

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TimeInput
import androidx.compose.material3.rememberTimePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.github.libretube.domain.settings.FloatTextSetting
import com.github.libretube.shared.ui.resources.Res
import com.github.libretube.shared.ui.resources.cancel
import com.github.libretube.shared.ui.resources.invalid_input
import com.github.libretube.shared.ui.resources.okay
import com.github.libretube.shared.ui.theme.ValueSlider
import kotlin.math.roundToInt
import org.jetbrains.compose.resources.stringResource

private const val TwoDigits = 2
private const val Noon = 12
private const val LastHour = 23
private const val LastMinute = 59

@Composable
internal fun ConfirmDialog(
    title: String,
    message: String,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
) = FormDialog(title, onConfirm, onDismiss, modifier) { Text(message) }

@Composable
internal fun FormDialog(
    title: String,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        modifier = modifier,
        title = { Text(title) },
        text = { Column(Modifier.verticalScroll(rememberScrollState())) { content() } },
        confirmButton = {
            TextButton(onConfirm) { Text(stringResource(Res.string.okay)) }
        },
        dismissButton = {
            TextButton(onDismiss) { Text(stringResource(Res.string.cancel)) }
        },
    )
}

@Composable
internal fun ChoiceDialog(
    title: String,
    options: List<Option>,
    selected: String,
    onSelect: (String) -> Unit,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val index = options.indexOfFirst { it.value == selected }.coerceAtLeast(0)
    AlertDialog(
        onDismissRequest = onDismiss,
        modifier = modifier,
        title = { Text(title) },
        text = {
            LazyColumn(
                Modifier.heightIn(max = 480.dp),
                state = rememberLazyListState(initialFirstVisibleItemIndex = index),
            ) {
                items(options, key = { it.value }) { option ->
                    RadioOption(
                        option.displayName(),
                        option.value == selected,
                        { onSelect(option.value) },
                    )
                }
            }
        },
        confirmButton = {},
        dismissButton = {
            TextButton(onDismiss) { Text(stringResource(Res.string.cancel)) }
        },
    )
}

@Composable internal fun Option.displayName(): String = label?.let { stringResource(it) } ?: text

@Composable
internal fun SliderDialog(
    title: String,
    setting: FloatTextSetting,
    initial: Float,
    onSave: (Float) -> Unit,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
) {
    var value by rememberSaveable { mutableFloatStateOf(initial) }
    val span = setting.range.endInclusive - setting.range.start
    FormDialog(title, { onSave(value) }, onDismiss, modifier) {
        Text(value.roundToInt().toString())
        ValueSlider(
            value,
            { value = it },
            valueRange = setting.range,
            steps = (span / setting.step).roundToInt() - 1,
        )
    }
}

@Composable
internal fun TextDialog(
    title: String,
    initial: String,
    onSave: (String) -> Unit,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
    isNumber: Boolean = false,
) {
    var text by rememberSaveable { mutableStateOf(initial) }
    var invalid by remember { mutableStateOf(false) }
    val save = {
        invalid = isNumber && text.trim().toIntOrNull() == null
        if (!invalid) onSave(text.trim())
    }
    FormDialog(title, save, onDismiss, modifier) {
        OutlinedTextField(
            text,
            { text = it },
            isError = invalid,
            supportingText = { if (invalid) Text(stringResource(Res.string.invalid_input)) },
            singleLine = true,
            keyboardOptions =
                KeyboardOptions(
                    keyboardType = if (isNumber) KeyboardType.Number else KeyboardType.Text,
                ),
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun TimeDialog(
    title: String,
    initial: String,
    onSave: (String) -> Unit,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val parts = initial.split(":").mapNotNull { it.toIntOrNull() }
    val state =
        rememberTimePickerState(
            parts.getOrElse(0) { Noon }.coerceIn(0, LastHour),
            parts.getOrElse(1) { 0 }.coerceIn(0, LastMinute),
        )
    FormDialog(title, { onSave(formatTime(state.hour, state.minute)) }, onDismiss, modifier) {
        TimeInput(state)
    }
}

/** `HH:mm`, the format the notification worker parses. */
internal fun formatTime(hour: Int, minute: Int): String =
    "${hour.toString().padStart(TwoDigits, '0')}:${minute.toString().padStart(TwoDigits, '0')}"

@Composable
internal fun RadioOption(
    text: String,
    selected: Boolean,
    onSelect: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Row(
        modifier
            .fillMaxWidth()
            .selectable(selected, role = Role.RadioButton, onClick = onSelect)
            .padding(vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        RadioButton(selected, onClick = null)
        Text(text, Modifier.padding(start = 16.dp))
    }
}

@Composable
internal fun CheckOption(
    text: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
) {
    Row(
        modifier
            .fillMaxWidth()
            .toggleable(checked, role = Role.Checkbox, onValueChange = onCheckedChange)
            .padding(vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Checkbox(checked, onCheckedChange = null)
        Text(text, Modifier.padding(start = 16.dp))
    }
}
