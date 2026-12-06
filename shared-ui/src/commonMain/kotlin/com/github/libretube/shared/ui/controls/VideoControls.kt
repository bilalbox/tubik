package com.github.libretube.shared.ui.controls

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LocalContentColor
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import com.github.libretube.shared.ui.audio.PlayAction
import com.github.libretube.shared.ui.resources.Res
import com.github.libretube.shared.ui.resources.forward
import com.github.libretube.shared.ui.resources.ic_forward
import com.github.libretube.shared.ui.resources.ic_next
import com.github.libretube.shared.ui.resources.ic_pause
import com.github.libretube.shared.ui.resources.ic_play
import com.github.libretube.shared.ui.resources.ic_prev
import com.github.libretube.shared.ui.resources.ic_restart
import com.github.libretube.shared.ui.resources.ic_rewind
import com.github.libretube.shared.ui.resources.pause
import com.github.libretube.shared.ui.resources.rewind
import com.github.libretube.shared.ui.resources.tooltip_play
import com.github.libretube.shared.ui.theme.TubikScrims
import org.jetbrains.compose.resources.DrawableResource
import org.jetbrains.compose.resources.painterResource
import org.jetbrains.compose.resources.stringResource

private val ControlScrim =
    Brush.verticalGradient(
        0f to TubikScrims.OverlayEdge,
        0.28f to TubikScrims.OverlayMid,
        0.72f to TubikScrims.OverlayMid,
        1f to TubikScrims.OverlayEdge,
    )

/** Everything on top of a video: the controls, and gestures next to them. */
@Composable
fun VideoControls(ui: VideoControlsUi, modifier: Modifier = Modifier) {
    val controller = ui.controller
    // a video isn't read from right to left
    CompositionLocalProvider(
        LocalContentColor provides Color.White,
        LocalLayoutDirection provides LayoutDirection.Ltr,
    ) {
        // in the mini player touches are for what the video is in
        val touch =
            ui.gestures
                ?.takeIf { controller.isEnabled }
                ?.let {
                    // a screen reader can't tap next to the buttons
                    Modifier.videoGestures(it).semantics {
                        onClick {
                            controller.toggle()
                            true
                        }
                    }
                }
        Box(modifier.fillMaxSize().then(touch ?: Modifier)) {
            if (controller.isEnabled) {
                AnimatedVisibility(controller.isShown, Modifier, fadeIn(), fadeOut()) {
                    ShownControls(ui)
                }
                Gestures(ui)
            }
            Notices(ui)
        }
    }
}

@Composable
private fun ShownControls(ui: VideoControlsUi) {
    val controller = ui.controller
    val state = controller.state
    val isLocked = controller.isLocked
    val sides = if (state.avoidsCutout) 20.dp else 0.dp
    val backdrop = if (isLocked) Modifier else Modifier.background(ControlScrim)
    Box(Modifier.fillMaxSize().then(backdrop)) {
        TopBar(
            ui,
            Modifier.padding(top = if (state.isFullscreen) 18.dp else 0.dp)
                .padding(horizontal = sides),
        )
        if (!isLocked) {
            CenterButtons(ui, Modifier.align(Alignment.Center))
            BottomBar(
                ui,
                Modifier.align(Alignment.BottomCenter)
                    .padding(bottom = if (state.isFullscreen) 20.dp else 0.dp)
                    .padding(horizontal = sides),
            )
        }
    }
}

@Composable
private fun CenterButtons(ui: VideoControlsUi, modifier: Modifier = Modifier) {
    val state = ui.controller.state
    val (icon, label) =
        when (state.playAction) {
            PlayAction.PLAY -> Res.drawable.ic_play to Res.string.tooltip_play
            PlayAction.PAUSE -> Res.drawable.ic_pause to Res.string.pause
            PlayAction.RESTART -> Res.drawable.ic_restart to Res.string.tooltip_play
        }
    Row(
        modifier.fillMaxWidth(),
        Arrangement.spacedBy(12.dp, Alignment.CenterHorizontally),
        Alignment.CenterVertically,
    ) {
        state.seekSeconds?.let {
            ControlButton(
                Res.drawable.ic_rewind,
                stringResource(Res.string.rewind),
                ui,
                VideoAction.REWIND,
            )
        }
        if (state.hasPrevious) ControlButton(Res.drawable.ic_prev, null, ui, VideoAction.PREVIOUS)
        ControlButton(icon, stringResource(label), ui, VideoAction.TOGGLE_PLAYING, size = 52.dp)
        if (state.hasNext) ControlButton(Res.drawable.ic_next, null, ui, VideoAction.NEXT)
        state.seekSeconds?.let {
            ControlButton(
                Res.drawable.ic_forward,
                stringResource(Res.string.forward),
                ui,
                VideoAction.FORWARD,
            )
        }
    }
}

@Composable
internal fun ControlButton(
    icon: DrawableResource,
    label: String?,
    ui: VideoControlsUi,
    action: VideoAction,
    modifier: Modifier = Modifier,
    size: Dp = 24.dp,
) {
    IconButton(
        {
            ui.controller.onTouched()
            ui.host.run(action)
        },
        modifier.size(size + 20.dp),
    ) {
        Icon(painterResource(icon), label, Modifier.size(size))
    }
}
