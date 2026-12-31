package com.github.libretube.shared.ui.player

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.dp
import com.github.libretube.shared.ui.resources.Res
import com.github.libretube.shared.ui.resources.playback_speed
import com.github.libretube.shared.ui.resources.skip_silence
import com.github.libretube.shared.ui.settings.ToggleRow
import com.github.libretube.shared.ui.theme.ValueSlider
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
            Modifier.padding(start = 24.dp, end = 24.dp, bottom = 12.dp),
        )
        ToggleRow(
            stringResource(Res.string.skip_silence),
            null,
            controller.skipsSilence,
            controller::skipSilence,
            // to the margin of a sheet, which is wider than that of a screen
            Modifier.padding(horizontal = 8.dp),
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
