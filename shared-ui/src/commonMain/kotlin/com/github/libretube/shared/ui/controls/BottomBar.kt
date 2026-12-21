package com.github.libretube.shared.ui.controls

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.github.libretube.shared.ui.browse.formatDuration
import com.github.libretube.shared.ui.resources.Res
import com.github.libretube.shared.ui.resources.captions
import com.github.libretube.shared.ui.resources.ic_arrow_right
import com.github.libretube.shared.ui.resources.ic_caption
import com.github.libretube.shared.ui.resources.ic_fullscreen
import com.github.libretube.shared.ui.resources.ic_fullscreen_exit
import com.github.libretube.shared.ui.resources.ic_next
import com.github.libretube.shared.ui.resources.ic_volume_off
import com.github.libretube.shared.ui.resources.ic_volume_up
import com.github.libretube.shared.ui.resources.live
import com.github.libretube.shared.ui.resources.skip_segment
import com.github.libretube.shared.ui.resources.tooltip_fullscreen
import com.github.libretube.shared.ui.theme.TubikScrims
import com.github.libretube.shared.ui.theme.ValueSlider
import org.jetbrains.compose.resources.painterResource
import org.jetbrains.compose.resources.stringResource

private const val MillisPerSecond = 1000L
private val VolumeSliderWidth = 84.dp
private val SpeedPillShape = RoundedCornerShape(6.dp)

@Composable
internal fun BottomBar(ui: VideoControlsUi, modifier: Modifier = Modifier) {
    val state = ui.controller.state
    Column(modifier.fillMaxWidth()) {
        Row(
            Modifier.fillMaxWidth().padding(start = 16.dp, end = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Times(ui)
            Box(Modifier.weight(1f).padding(horizontal = 12.dp)) {
                state.chapter?.let { Chapter(it, ui) }
            }
            state.volume?.let { volume ->
                VolumeControls(volume, state.isUserMuted, ui)
            }
            if (state.hasCaptions) {
                ControlButton(
                    Res.drawable.ic_caption,
                    stringResource(Res.string.captions),
                    ui,
                    VideoAction.CAPTIONS,
                )
            }
            state.speedLabel?.let { label -> SpeedPill(label, ui) }
            if (state.canSkipSegment) {
                // only an icon, as there may be no room for more
                val skip = stringResource(Res.string.skip_segment)
                ControlButton(Res.drawable.ic_next, skip, ui, VideoAction.SKIP_SEGMENT)
            }
            ControlButton(
                if (state.isFullscreen) Res.drawable.ic_fullscreen_exit
                else Res.drawable.ic_fullscreen,
                stringResource(Res.string.tooltip_fullscreen),
                ui,
                VideoAction.FULLSCREEN,
            )
        }
        TimeBar(ui)
    }
}

@Composable
private fun VolumeControls(volume: Float, isUserMuted: Boolean, ui: VideoControlsUi) {
    val muted = isUserMuted || volume <= 0f
    ControlButton(
        if (muted) Res.drawable.ic_volume_off else Res.drawable.ic_volume_up,
        if (muted) "Unmute" else "Mute",
        ui,
        VideoAction.TOGGLE_MUTE,
    )
    ValueSlider(
        value = if (isUserMuted) 0f else volume.coerceIn(0f, 1f),
        onValueChange = {
            ui.controller.onTouched()
            ui.host.setVolume(it)
        },
        modifier = Modifier.width(VolumeSliderWidth).padding(end = 6.dp),
        colors =
            SliderDefaults.colors(
                thumbColor = Color.White,
                activeTrackColor = Color.White,
                inactiveTrackColor = TubikScrims.TrackLight,
            ),
    )
}

@Composable
private fun SpeedPill(label: String, ui: VideoControlsUi) {
    Surface(
        Modifier.padding(horizontal = 4.dp).clickable {
            ui.controller.onTouched()
            ui.host.run(VideoAction.SPEED)
        },
        shape = SpeedPillShape,
        color = TubikScrims.Badge,
        contentColor = Color.White,
    ) {
        Text(
            label,
            Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
            style = MaterialTheme.typography.labelMedium,
            fontWeight = FontWeight.SemiBold,
        )
    }
}

@Composable
private fun Chapter(name: String, ui: VideoControlsUi) {
    Row(
        Modifier.clickable {
            ui.controller.onTouched()
            ui.host.run(VideoAction.CHAPTERS)
        },
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            name,
            Modifier.weight(1f, fill = false),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            style = MaterialTheme.typography.bodyMedium,
        )
        Icon(painterResource(Res.drawable.ic_arrow_right), null, Modifier.size(20.dp))
    }
}

@Composable
private fun Times(ui: VideoControlsUi) {
    val state = ui.controller.state
    val position = (ui.controller.drag.position ?: ui.controller.positionMillis) / MillisPerSecond
    val duration = state.durationMillis / MillisPerSecond
    Row {
        if (state.isLive) {
            Time(stringResource(Res.string.live), ui, VideoAction.LIVE_EDGE)
        } else {
            Time(formatDuration(position), ui, null)
        }
        Time("  •  ", ui, null)
        if (state.showsTimeLeft || state.isLive) {
            val left = (duration - position).coerceAtLeast(0)
            Time("-${formatDuration(left)}", ui, VideoAction.TIME_LEFT)
        } else {
            val shortened = state.shortenedMillis?.let { formatDuration(it / MillisPerSecond) }
            val rest = shortened?.let { " ($it)" }.orEmpty()
            Time(formatDuration(duration) + rest, ui, VideoAction.TIME_LEFT)
        }
    }
}

@Composable
private fun Time(text: String, ui: VideoControlsUi, action: VideoAction?) {
    val click =
        if (action == null) Modifier
        else
            Modifier.clickable {
                ui.controller.onTouched()
                ui.host.run(action)
            }
    Text(
        text,
        click,
        fontWeight = FontWeight.Bold,
        maxLines = 1,
        style = MaterialTheme.typography.bodyMedium,
    )
}
