package com.github.libretube.shared.ui.controls

import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.scale
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.github.libretube.shared.ui.resources.Res
import com.github.libretube.shared.ui.resources.ic_close
import com.github.libretube.shared.ui.resources.ic_locked
import com.github.libretube.shared.ui.resources.ic_pin
import com.github.libretube.shared.ui.resources.ic_pinned
import com.github.libretube.shared.ui.resources.ic_player_settings
import com.github.libretube.shared.ui.resources.ic_queue
import com.github.libretube.shared.ui.resources.ic_sb_disabled
import com.github.libretube.shared.ui.resources.ic_sb_enabled
import com.github.libretube.shared.ui.resources.ic_unlocked
import com.github.libretube.shared.ui.resources.player_autoplay
import com.github.libretube.shared.ui.resources.queue
import com.github.libretube.shared.ui.resources.screen_pin
import com.github.libretube.shared.ui.resources.screen_pinned
import com.github.libretube.shared.ui.resources.tooltip_close
import com.github.libretube.shared.ui.resources.tooltip_locked
import com.github.libretube.shared.ui.resources.tooltip_options
import com.github.libretube.shared.ui.resources.tooltip_sponsorblock
import com.github.libretube.shared.ui.resources.tooltip_unlocked
import org.jetbrains.compose.resources.painterResource
import org.jetbrains.compose.resources.stringResource

private const val SwitchScale = 0.7f

@Composable
internal fun TopBar(ui: VideoControlsUi, modifier: Modifier = Modifier) {
    val state = ui.controller.state
    val isLocked = ui.controller.isLocked
    Row(modifier.fillMaxWidth().padding(4.dp), verticalAlignment = Alignment.CenterVertically) {
        if (!isLocked) {
            val close = stringResource(Res.string.tooltip_close)
            ControlButton(Res.drawable.ic_close, close, ui, VideoAction.CLOSE)
        }
        if (state.showLockButton) LockButton(ui)
        if (isLocked) return@Row
        if (state.isFullscreen) {
            Text(
                state.title,
                Modifier.weight(1f).padding(horizontal = 8.dp),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                style = MaterialTheme.typography.titleMedium,
            )
        } else Spacer(Modifier.weight(1f))
        Options(ui)
    }
}

@Composable
private fun LockButton(ui: VideoControlsUi) {
    val isLocked = ui.controller.isLocked
    IconButton(
        {
            ui.controller.onTouched()
            ui.controller.toggleLock()
        },
        Modifier.size(44.dp),
    ) {
        Icon(
            painterResource(if (isLocked) Res.drawable.ic_locked else Res.drawable.ic_unlocked),
            stringResource(
                if (isLocked) Res.string.tooltip_unlocked else Res.string.tooltip_locked,
            ),
            Modifier.size(24.dp),
        )
    }
}

@Composable
private fun Options(ui: VideoControlsUi) {
    val state = ui.controller.state
    val autoplay = stringResource(Res.string.player_autoplay)
    Row(verticalAlignment = Alignment.CenterVertically) {
        Switch(
            state.playsNext,
            {
                ui.controller.onTouched()
                ui.host.run(VideoAction.AUTOPLAY)
            },
            Modifier.scale(SwitchScale).semantics { contentDescription = autoplay },
        )
        state.sponsorBlock?.let {
            ControlButton(
                if (it) Res.drawable.ic_sb_enabled else Res.drawable.ic_sb_disabled,
                stringResource(Res.string.tooltip_sponsorblock),
                ui,
                VideoAction.SPONSOR_BLOCK,
            )
        }
        val queue = stringResource(Res.string.queue)
        ControlButton(Res.drawable.ic_queue, queue, ui, VideoAction.QUEUE)
        if (state.screenPin != ScreenPinState.HIDDEN) {
            val isPinned = state.screenPin == ScreenPinState.PINNED
            ControlButton(
                if (isPinned) Res.drawable.ic_pinned else Res.drawable.ic_pin,
                stringResource(if (isPinned) Res.string.screen_pinned else Res.string.screen_pin),
                ui,
                VideoAction.SCREEN_PIN,
            )
        }
        ControlButton(
            Res.drawable.ic_player_settings,
            stringResource(Res.string.tooltip_options),
            ui,
            VideoAction.OPTIONS,
        )
    }
}
