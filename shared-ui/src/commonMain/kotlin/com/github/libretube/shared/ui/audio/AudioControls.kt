package com.github.libretube.shared.ui.audio

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.github.libretube.shared.ui.browse.formatDuration
import com.github.libretube.shared.ui.resources.Res
import com.github.libretube.shared.ui.resources.chapters
import com.github.libretube.shared.ui.resources.forward
import com.github.libretube.shared.ui.resources.ic_check
import com.github.libretube.shared.ui.resources.ic_forward_md
import com.github.libretube.shared.ui.resources.ic_frame
import com.github.libretube.shared.ui.resources.ic_next
import com.github.libretube.shared.ui.resources.ic_pause
import com.github.libretube.shared.ui.resources.ic_play
import com.github.libretube.shared.ui.resources.ic_prev
import com.github.libretube.shared.ui.resources.ic_queue
import com.github.libretube.shared.ui.resources.ic_restart
import com.github.libretube.shared.ui.resources.ic_rewind_md
import com.github.libretube.shared.ui.resources.ic_sleep
import com.github.libretube.shared.ui.resources.ic_speed
import com.github.libretube.shared.ui.resources.ic_video
import com.github.libretube.shared.ui.resources.next_video
import com.github.libretube.shared.ui.resources.pause
import com.github.libretube.shared.ui.resources.playback_speed
import com.github.libretube.shared.ui.resources.player_autoplay
import com.github.libretube.shared.ui.resources.previous_video
import com.github.libretube.shared.ui.resources.queue
import com.github.libretube.shared.ui.resources.rewind
import com.github.libretube.shared.ui.resources.sleep_timer
import com.github.libretube.shared.ui.resources.tooltip_play
import com.github.libretube.shared.ui.resources.video
import com.github.libretube.shared.ui.theme.TubikSpacing
import com.github.libretube.shared.ui.theme.ValueSlider
import org.jetbrains.compose.resources.DrawableResource
import org.jetbrains.compose.resources.StringResource
import org.jetbrains.compose.resources.painterResource
import org.jetbrains.compose.resources.stringResource

/** Visible, but weaker than what was played. */
private const val UnplayedAlpha = 0.45f

private const val MillisPerSecond = 1000L
private val ButtonsWidth = 360.dp
private val PlaySize = 72.dp
private val SkipSize = 48.dp

@Composable
internal fun TimeBar(ui: AudioPlayerUi) {
    val controller = ui.controller
    val duration = controller.state.durationMillis
    Column(Modifier.fillMaxWidth().padding(horizontal = TubikSpacing.Page)) {
        ValueSlider(
            if (duration > 0) controller.shownPosition.toFloat() else 0f,
            { controller.drag(it.toLong()) },
            enabled = duration > 0,
            valueRange = 0f..duration.coerceAtLeast(1).toFloat(),
            onValueChangeFinished = { controller.endDrag(ui.host::seekTo) },
            colors =
                SliderDefaults.colors(
                    inactiveTrackColor =
                        MaterialTheme.colorScheme.outline.copy(alpha = UnplayedAlpha),
                ),
        )
        if (duration > 0) {
            Row {
                Time(controller.shownPosition)
                Spacer(Modifier.weight(1f))
                Time(duration)
            }
        }
    }
}

@Composable
private fun Time(millis: Long) =
    Text(
        formatDuration(millis / MillisPerSecond),
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        style = MaterialTheme.typography.labelMedium,
    )

/** Only what plays and pauses stands out. */
@Composable
internal fun PlayButtons(ui: AudioPlayerUi) {
    val (icon, label) =
        when (ui.controller.state.playAction) {
            PlayAction.PLAY -> Res.drawable.ic_play to Res.string.tooltip_play
            PlayAction.PAUSE -> Res.drawable.ic_pause to Res.string.pause
            PlayAction.RESTART -> Res.drawable.ic_restart to Res.string.tooltip_play
        }
    val host = ui.host
    Box(Modifier.fillMaxWidth().padding(horizontal = TubikSpacing.Page), Alignment.Center) {
        Row(
            Modifier.widthIn(max = ButtonsWidth).fillMaxWidth(),
            Arrangement.SpaceBetween,
            Alignment.CenterVertically,
        ) {
            SideButton(Res.drawable.ic_prev, Res.string.previous_video) { host.skip(next = false) }
            SideButton(Res.drawable.ic_rewind_md, Res.string.rewind) { host.seek(forward = false) }
            FilledIconButton(host::togglePlaying, Modifier.size(PlaySize)) {
                Icon(painterResource(icon), stringResource(label), Modifier.size(40.dp))
            }
            SideButton(Res.drawable.ic_forward_md, Res.string.forward) { host.seek(forward = true) }
            SideButton(Res.drawable.ic_next, Res.string.next_video) { host.skip(next = true) }
        }
    }
}

@Composable
private fun SideButton(icon: DrawableResource, label: StringResource, onClick: () -> Unit) {
    IconButton(onClick, Modifier.size(SkipSize)) {
        Icon(painterResource(icon), stringResource(label), Modifier.size(32.dp))
    }
}

@Composable
internal fun Destinations(ui: AudioPlayerUi) {
    val open = ui.host::open
    // large text moves Autoplay below the buttons
    FlowRow(
        Modifier.fillMaxWidth()
            .padding(horizontal = TubikSpacing.Sm)
            .padding(bottom = TubikSpacing.Sm),
        Arrangement.SpaceBetween,
        itemVerticalAlignment = Alignment.CenterVertically,
    ) {
        Row {
            Destination(Res.drawable.ic_queue, Res.string.queue) {
                open(AudioPlayerDestination.QUEUE)
            }
            if (ui.controller.state.hasChapters) {
                Destination(Res.drawable.ic_frame, Res.string.chapters) {
                    open(AudioPlayerDestination.CHAPTERS)
                }
            }
            Destination(Res.drawable.ic_speed, Res.string.playback_speed) {
                open(AudioPlayerDestination.SPEED)
            }
            Destination(Res.drawable.ic_sleep, Res.string.sleep_timer) {
                open(AudioPlayerDestination.SLEEP_TIMER)
            }
            Destination(Res.drawable.ic_video, Res.string.video) {
                open(AudioPlayerDestination.VIDEO)
            }
        }
        val playsNext = ui.controller.state.playsNext
        FilterChip(
            playsNext,
            { ui.host.changePlaysNext(!playsNext) },
            { Text(stringResource(Res.string.player_autoplay)) },
            Modifier.padding(horizontal = TubikSpacing.Sm),
            leadingIcon = if (playsNext) ({ Checked() }) else null,
            colors =
                FilterChipDefaults.filterChipColors(
                    // the usual color can't be told from the background of the player
                    selectedContainerColor = MaterialTheme.colorScheme.surfaceContainerHighest,
                ),
        )
    }
}

@Composable
private fun Checked() {
    Icon(
        painterResource(Res.drawable.ic_check),
        contentDescription = null,
        modifier = Modifier.size(FilterChipDefaults.IconSize),
    )
}

@Composable
private fun Destination(icon: DrawableResource, label: StringResource, onClick: () -> Unit) {
    IconButton(onClick) { Icon(painterResource(icon), stringResource(label)) }
}
