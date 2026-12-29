package com.github.libretube.shared.ui.controls

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.unit.dp
import com.github.libretube.shared.ui.audio.LevelBar
import com.github.libretube.shared.ui.audio.OverloadMute
import com.github.libretube.shared.ui.browse.Scrim
import com.github.libretube.shared.ui.resources.Res
import com.github.libretube.shared.ui.resources.auto
import com.github.libretube.shared.ui.resources.brightness
import com.github.libretube.shared.ui.resources.cancel
import com.github.libretube.shared.ui.resources.ic_brightness
import com.github.libretube.shared.ui.resources.ic_brightness_auto
import com.github.libretube.shared.ui.resources.ic_forward
import com.github.libretube.shared.ui.resources.ic_next
import com.github.libretube.shared.ui.resources.ic_rewind
import com.github.libretube.shared.ui.resources.ic_volume_off
import com.github.libretube.shared.ui.resources.ic_volume_up
import com.github.libretube.shared.ui.resources.play_next
import com.github.libretube.shared.ui.resources.playing_next
import com.github.libretube.shared.ui.resources.skip_segment
import com.github.libretube.shared.ui.resources.volume
import org.jetbrains.compose.resources.painterResource
import org.jetbrains.compose.resources.stringResource

/** What is shown whether or not the controls are. */
@Composable
internal fun BoxScope.Notices(ui: VideoControlsUi) {
    val controller = ui.controller
    val state = controller.state
    if (state.isLoading) CircularProgressIndicator(Modifier.align(Alignment.Center))
    if (!state.isMini) {
        CountdownNotice(controller.countdown, hasButtons = !state.isInPictureInPicture)
    }
    if (state.isMini || state.isInPictureInPicture) return
    // silence is never left unexplained
    if (state.isMuted) {
        // below the buttons, if there are any
        val top =
            when {
                !controller.isShown -> 8.dp
                state.isFullscreen -> 68.dp
                else -> 48.dp
            }
        OverloadMute(
            Modifier.align(Alignment.TopCenter).padding(top = top),
            isUnavailable = state.isMusicRemovalUnavailable,
        )
    }
    // otherwise it is among the controls
    val isFree = !controller.isEnabled || !controller.isShown || controller.isLocked
    if (state.canSkipSegment && isFree) {
        SkipButton(ui, Modifier.align(Alignment.CenterEnd))
    }
}

@Composable
private fun SkipButton(ui: VideoControlsUi, modifier: Modifier = Modifier) {
    val shape = RoundedCornerShape(12.dp)
    Row(
        modifier
            .padding(end = 16.dp)
            .clip(shape)
            .background(Scrim, shape)
            .clickable {
                ui.controller.onTouched()
                ui.host.run(VideoAction.SKIP_SEGMENT)
            }
            .padding(horizontal = 12.dp, vertical = 6.dp),
        Arrangement.spacedBy(8.dp),
        Alignment.CenterVertically,
    ) {
        Text(
            stringResource(Res.string.skip_segment),
            maxLines = 1,
            style = MaterialTheme.typography.titleSmall,
        )
        Icon(painterResource(Res.drawable.ic_next), null, Modifier.size(16.dp))
    }
}

@Composable
fun CountdownNotice(
    countdown: Countdown,
    modifier: Modifier = Modifier,
    hasButtons: Boolean = true,
) {
    val seconds = countdown.seconds ?: return
    Column(
        modifier.fillMaxSize().background(Scrim),
        Arrangement.spacedBy(12.dp, Alignment.CenterVertically),
        Alignment.CenterHorizontally,
    ) {
        Text(stringResource(Res.string.playing_next, seconds.toString()))
        if (!hasButtons) return@Column
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            OutlinedButton(countdown::cancel) { Text(stringResource(Res.string.cancel)) }
            Button(countdown::playNow) { Text(stringResource(Res.string.play_next)) }
        }
    }
}

@Composable
internal fun BoxScope.Gestures(ui: VideoControlsUi) {
    val gestures = ui.feedback
    gestures.seeked?.let { forward ->
        val side = if (forward) Alignment.CenterEnd else Alignment.CenterStart
        Seeked(forward, ui.seekSeconds(), Modifier.align(side).padding(horizontal = 64.dp))
    }
    if (ui.controller.state.isFastForward) {
        Row(
            Modifier.align(Alignment.TopCenter)
                .padding(top = 24.dp)
                .background(Scrim, RoundedCornerShape(16.dp))
                .padding(horizontal = 12.dp, vertical = 4.dp),
            Arrangement.spacedBy(4.dp),
            Alignment.CenterVertically,
        ) {
            Icon(painterResource(Res.drawable.ic_next), null, Modifier.size(20.dp))
        }
    }
    gestures.volume.shown?.let {
        LevelBar(
            it,
            it.toString(),
            if (it == 0) Res.drawable.ic_volume_off else Res.drawable.ic_volume_up,
            stringResource(Res.string.volume),
            Modifier.align(Alignment.CenterStart).padding(start = 36.dp),
        )
    }
    gestures.brightness.shown?.let {
        val isAutomatic = gestures.brightness.isAutomatic
        LevelBar(
            it,
            if (isAutomatic) stringResource(Res.string.auto) else it.toString(),
            if (isAutomatic) Res.drawable.ic_brightness_auto else Res.drawable.ic_brightness,
            stringResource(Res.string.brightness),
            Modifier.align(Alignment.CenterEnd).padding(end = 36.dp),
        )
    }
}

@Composable
private fun Seeked(forward: Boolean, seconds: Long, modifier: Modifier = Modifier) {
    Box(modifier.background(Scrim, RoundedCornerShape(32.dp)).padding(12.dp), Alignment.Center) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            val icon = if (forward) Res.drawable.ic_forward else Res.drawable.ic_rewind
            Icon(painterResource(icon), null, Modifier.size(36.dp))
            Text(seconds.toString())
        }
    }
}
