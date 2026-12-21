package com.github.libretube.shared.ui.audio

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedIconButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.github.libretube.shared.ui.browse.formatDuration
import com.github.libretube.shared.ui.resources.Res
import com.github.libretube.shared.ui.resources.chapters
import com.github.libretube.shared.ui.resources.forward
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
import com.github.libretube.shared.ui.resources.ic_three_dots
import com.github.libretube.shared.ui.resources.ic_video
import com.github.libretube.shared.ui.resources.pause
import com.github.libretube.shared.ui.resources.playback_speed
import com.github.libretube.shared.ui.resources.queue
import com.github.libretube.shared.ui.resources.rewind
import com.github.libretube.shared.ui.resources.sleep_timer
import com.github.libretube.shared.ui.resources.tooltip_options
import com.github.libretube.shared.ui.resources.tooltip_play
import com.github.libretube.shared.ui.resources.video
import com.github.libretube.shared.ui.theme.ValueSlider
import org.jetbrains.compose.resources.DrawableResource
import org.jetbrains.compose.resources.StringResource
import org.jetbrains.compose.resources.painterResource
import org.jetbrains.compose.resources.stringResource

private const val MillisPerSecond = 1000L
private val ButtonsWidth = 360.dp
private const val SideWeight = 2f
private const val PlayWeight = 3f

@Composable
internal fun TimeBar(ui: AudioPlayerUi) {
    val controller = ui.controller
    val duration = controller.state.durationMillis
    Column(Modifier.fillMaxWidth().padding(horizontal = 8.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            OutlinedIconButton({ ui.host.skip(next = false) }) {
                Icon(painterResource(Res.drawable.ic_prev), contentDescription = null)
            }
            ValueSlider(
                if (duration > 0) controller.shownPosition.toFloat() else 0f,
                { controller.drag(it.toLong()) },
                Modifier.weight(1f).padding(horizontal = 8.dp),
                enabled = duration > 0,
                valueRange = 0f..duration.coerceAtLeast(1).toFloat(),
                onValueChangeFinished = { controller.endDrag(ui.host::seekTo) },
            )
            OutlinedIconButton({ ui.host.skip(next = true) }) {
                Icon(painterResource(Res.drawable.ic_next), contentDescription = null)
            }
        }
        if (duration > 0) {
            Row(Modifier.padding(horizontal = 32.dp)) {
                Text(formatDuration(controller.shownPosition / MillisPerSecond))
                Spacer(Modifier.weight(1f))
                Text(formatDuration(duration / MillisPerSecond))
            }
        }
    }
}

@Composable
internal fun PlayButtons(ui: AudioPlayerUi) {
    val (icon, label) =
        when (ui.controller.state.playAction) {
            PlayAction.PLAY -> Res.drawable.ic_play to Res.string.tooltip_play
            PlayAction.PAUSE -> Res.drawable.ic_pause to Res.string.pause
            PlayAction.RESTART -> Res.drawable.ic_restart to Res.string.tooltip_play
        }
    Box(Modifier.fillMaxWidth().padding(horizontal = 24.dp), Alignment.Center) {
        Row(
            Modifier.widthIn(max = ButtonsWidth),
            Arrangement.spacedBy(8.dp),
            Alignment.CenterVertically,
        ) {
            BigButton(
                Res.drawable.ic_rewind_md,
                stringResource(Res.string.rewind),
                { ui.host.seek(forward = false) },
                Modifier.weight(SideWeight),
            )
            BigButton(
                icon,
                stringResource(label),
                ui.host::togglePlaying,
                Modifier.weight(PlayWeight),
                55.dp,
            )
            BigButton(
                Res.drawable.ic_forward_md,
                stringResource(Res.string.forward),
                { ui.host.seek(forward = true) },
                Modifier.weight(SideWeight),
            )
        }
    }
}

@Composable
private fun BigButton(
    icon: DrawableResource,
    label: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    size: Dp = 40.dp,
) {
    FilledIconButton(onClick, modifier.height(72.dp)) {
        Icon(painterResource(icon), label, Modifier.size(size))
    }
}

@Composable
internal fun Destinations(ui: AudioPlayerUi) {
    Row(
        Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        val open = ui.host::open
        Destination(Res.drawable.ic_queue, Res.string.queue) { open(AudioPlayerDestination.QUEUE) }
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
        Destination(Res.drawable.ic_video, Res.string.video) { open(AudioPlayerDestination.VIDEO) }
        Spacer(Modifier.weight(1f))
        FilledIconButton({ open(AudioPlayerDestination.OPTIONS) }) {
            Icon(
                painterResource(Res.drawable.ic_three_dots),
                stringResource(Res.string.tooltip_options),
            )
        }
    }
}

@Composable
private fun Destination(icon: DrawableResource, label: StringResource, onClick: () -> Unit) {
    IconButton(onClick) { Icon(painterResource(icon), stringResource(label)) }
}
