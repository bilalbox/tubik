package com.github.libretube.shared.ui.player

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SuggestionChip
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.github.libretube.shared.ui.browse.formatDuration
import com.github.libretube.shared.ui.resources.Res
import com.github.libretube.shared.ui.resources.disable_sleep_timer
import com.github.libretube.shared.ui.resources.invalid_input
import com.github.libretube.shared.ui.resources.sleep_timer
import com.github.libretube.shared.ui.resources.sleep_timer_chip_minutes
import com.github.libretube.shared.ui.resources.start_sleep_timer
import com.github.libretube.shared.ui.resources.time_in_minutes
import kotlinx.coroutines.delay
import org.jetbrains.compose.resources.pluralStringResource
import org.jetbrains.compose.resources.stringResource

private const val UpdateMillis = 500L
private const val MillisPerSecond = 1000L
private const val MaxMinutes = 24 * 60L
private val QuickMinutes = listOf(10, 20, 30, 45, 60)

@Composable
internal fun SleepTimerContent(timer: SleepTimerControl, modifier: Modifier = Modifier) {
    var millisLeft by remember { mutableLongStateOf(timer.timeLeftMillis) }
    LaunchedEffect(timer, millisLeft > 0) {
        while (millisLeft > 0) {
            delay(UpdateMillis)
            millisLeft = timer.timeLeftMillis
        }
    }
    Column(
        modifier
            .fillMaxWidth()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 24.dp)
            .padding(bottom = 16.dp),
        Arrangement.spacedBy(12.dp),
    ) {
        Text(
            stringResource(Res.string.sleep_timer),
            style = MaterialTheme.typography.titleLarge,
        )
        if (millisLeft > 0) {
            Text(
                formatDuration(millisLeft / MillisPerSecond),
                style = MaterialTheme.typography.displaySmall,
            )
            Button({
                timer.stop()
                millisLeft = timer.timeLeftMillis
            }) {
                Text(stringResource(Res.string.disable_sleep_timer))
            }
        } else {
            TimerStart {
                timer.start(it)
                millisLeft = timer.timeLeftMillis
            }
        }
    }
}

@Composable
private fun TimerStart(onStart: (Long) -> Unit) {
    var text by remember { mutableStateOf("") }
    val minutes = text.trim().toLongOrNull()?.takeIf { it in 1..MaxMinutes }
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            QuickMinutes.forEach {
                val label = pluralStringResource(Res.plurals.sleep_timer_chip_minutes, it, it)
                SuggestionChip({ onStart(it.toLong()) }, { Text(label) })
            }
        }
        val isWrong = text.isNotBlank() && minutes == null
        OutlinedTextField(
            text,
            { text = it },
            Modifier.fillMaxWidth(),
            label = { Text(stringResource(Res.string.time_in_minutes)) },
            isError = isWrong,
            supportingText =
                if (isWrong) {
                    { Text(stringResource(Res.string.invalid_input)) }
                } else {
                    null
                },
            keyboardOptions =
                KeyboardOptions(
                    keyboardType = KeyboardType.Number,
                    imeAction = ImeAction.Done,
                ),
            keyboardActions = KeyboardActions(onDone = { minutes?.let(onStart) }),
            singleLine = true,
        )
        Button({ minutes?.let(onStart) }, enabled = minutes != null) {
            Text(stringResource(Res.string.start_sleep_timer))
        }
    }
}
