package com.github.libretube.shared.ui.player

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.github.libretube.shared.ui.resources.Res
import com.github.libretube.shared.ui.resources.ic_restart
import com.github.libretube.shared.ui.resources.playback_pitch
import com.github.libretube.shared.ui.resources.playback_pitch_semitone_error_input
import com.github.libretube.shared.ui.resources.playback_speed
import com.github.libretube.shared.ui.resources.reset
import com.github.libretube.shared.ui.resources.skip_silence
import com.github.libretube.shared.ui.settings.ToggleRow
import com.github.libretube.shared.ui.theme.ValueSlider
import org.jetbrains.compose.resources.painterResource
import org.jetbrains.compose.resources.stringResource

@Composable
internal fun PlaybackOptionsContent(
    controller: PlaybackController,
    modifier: Modifier = Modifier,
) {
    Column(modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(bottom = 16.dp)) {
        SpeedPicker(
            controller.speed,
            controller::choosePreferredSpeed,
            Modifier.padding(horizontal = 24.dp),
        )
        PitchPicker(
            controller.pitch,
            controller::changePitch,
            Modifier.padding(horizontal = 24.dp, vertical = 16.dp),
        )
        ToggleRow(
            stringResource(Res.string.skip_silence),
            null,
            controller.skipsSilence,
            controller::skipSilence,
        )
    }
}

@Composable
private fun SpeedPicker(
    speed: SpeedState,
    onChoose: (Float) -> Unit,
    modifier: Modifier = Modifier,
) {
    val title = stringResource(Res.string.playback_speed)
    val label = formatSpeed(speed.effective)
    Column(modifier) {
        Heading(title, label)
        ValueSlider(
            speed.effective.coerceIn(SpeedState.MinSpeed, speed.max),
            onChoose,
            Modifier.semantics {
                contentDescription = title
                stateDescription = label
            },
            valueRange = SpeedState.MinSpeed..speed.max,
            steps = speed.steps,
        )
        Row(
            Modifier.horizontalScroll(rememberScrollState()),
            Arrangement.spacedBy(8.dp),
        ) {
            speed.suggestions.forEach {
                FilterChip(it == speed.effective, { onChoose(it) }, { Text(formatSpeed(it)) })
            }
        }
    }
}

@Composable
private fun PitchPicker(pitch: Float, onChange: (Float) -> Unit, modifier: Modifier = Modifier) {
    val title = stringResource(Res.string.playback_pitch)
    val change = { semitones: Float -> onChange(Semitones.coerce(semitones)) }
    Column(modifier) {
        Heading(title, trimmed(pitch))
        ValueSlider(
            pitch,
            change,
            Modifier.semantics {
                contentDescription = title
                stateDescription = trimmed(pitch)
            },
            valueRange = -Semitones.OCTAVE.toFloat()..Semitones.OCTAVE.toFloat(),
        )
        Row(verticalAlignment = Alignment.CenterVertically) {
            TextButton({ change(pitch - 1) }) { Text("−1") }
            PitchField(pitch, onChange, Modifier.weight(1f, fill = false).widthIn(max = 280.dp))
            TextButton({ change(pitch + 1) }) { Text("+1") }
            if (pitch != 0f) {
                IconButton({ onChange(0f) }) {
                    Icon(
                        painterResource(Res.drawable.ic_restart),
                        stringResource(Res.string.reset),
                    )
                }
            }
        }
    }
}

@Composable
private fun PitchField(pitch: Float, onChange: (Float) -> Unit, modifier: Modifier = Modifier) {
    var text by remember(pitch) { mutableStateOf(trimmed(pitch)) }
    var isWrong by remember(pitch) { mutableStateOf(false) }
    val focus = LocalFocusManager.current
    OutlinedTextField(
        text,
        {
            text = it
            isWrong = false
        },
        modifier,
        label = { Text(stringResource(Res.string.playback_pitch)) },
        isError = isWrong,
        supportingText =
            if (isWrong) {
                {
                    val max = Semitones.OCTAVE.toString()
                    Text(stringResource(Res.string.playback_pitch_semitone_error_input, max))
                }
            } else {
                null
            },
        keyboardOptions =
            KeyboardOptions(keyboardType = KeyboardType.Text, imeAction = ImeAction.Done),
        keyboardActions =
            KeyboardActions(
                onDone = {
                    val entered = if (text.isBlank()) pitch else Semitones.parse(text)
                    isWrong = entered == null
                    if (entered != null) {
                        text = trimmed(entered)
                        onChange(entered)
                        focus.clearFocus()
                    }
                },
            ),
        singleLine = true,
    )
}

@Composable
private fun Heading(title: String, value: String) {
    Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween) {
        Text(title, style = MaterialTheme.typography.titleMedium)
        Text(
            value,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            style = MaterialTheme.typography.titleMedium,
        )
    }
}
