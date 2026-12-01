package com.github.libretube.shared.ui.miniplayer

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.github.libretube.shared.ui.audio.PlayAction
import com.github.libretube.shared.ui.resources.Res
import com.github.libretube.shared.ui.resources.ic_close
import com.github.libretube.shared.ui.resources.ic_pause
import com.github.libretube.shared.ui.resources.ic_play
import com.github.libretube.shared.ui.resources.ic_restart
import com.github.libretube.shared.ui.resources.ic_volume_off
import com.github.libretube.shared.ui.resources.music_removal_overload_muted
import com.github.libretube.shared.ui.resources.pause
import com.github.libretube.shared.ui.resources.tooltip_close
import com.github.libretube.shared.ui.resources.tooltip_play
import org.jetbrains.compose.resources.painterResource
import org.jetbrains.compose.resources.stringResource

/** @param picture the artwork or the video */
@Composable
fun MiniPlayer(
    state: MiniPlayerState,
    onTogglePlaying: () -> Unit,
    onClose: () -> Unit,
    modifier: Modifier = Modifier,
    picture: @Composable () -> Unit,
) {
    Row(modifier.padding(end = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.width(MiniPictureWidth).fillMaxHeight().padding(8.dp), Alignment.Center) {
            picture()
        }
        Text(
            state.title,
            Modifier.weight(1f).padding(horizontal = 8.dp),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        if (state.isMuted) {
            Icon(
                painterResource(Res.drawable.ic_volume_off),
                stringResource(Res.string.music_removal_overload_muted),
            )
        }
        val (icon, label) =
            when (state.playAction) {
                PlayAction.PLAY -> Res.drawable.ic_play to Res.string.tooltip_play
                PlayAction.PAUSE -> Res.drawable.ic_pause to Res.string.pause
                PlayAction.RESTART -> Res.drawable.ic_restart to Res.string.tooltip_play
            }
        IconButton(onTogglePlaying) { Icon(painterResource(icon), stringResource(label)) }
        IconButton(onClose) {
            Icon(painterResource(Res.drawable.ic_close), stringResource(Res.string.tooltip_close))
        }
    }
}
