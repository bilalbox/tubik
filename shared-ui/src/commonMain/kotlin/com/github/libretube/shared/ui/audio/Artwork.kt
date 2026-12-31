package com.github.libretube.shared.ui.audio

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.github.libretube.shared.ui.browse.Scrim
import com.github.libretube.shared.ui.resources.Res
import com.github.libretube.shared.ui.resources.ic_audio
import com.github.libretube.shared.ui.resources.ic_volume_off
import com.github.libretube.shared.ui.resources.ic_volume_up
import com.github.libretube.shared.ui.resources.music_removal_overload_muted
import com.github.libretube.shared.ui.resources.music_removal_unavailable_muted
import com.github.libretube.shared.ui.resources.volume
import com.github.libretube.shared.ui.theme.TubikScrims
import com.github.libretube.shared.ui.theme.TubikSpacing
import org.jetbrains.compose.resources.DrawableResource
import org.jetbrains.compose.resources.painterResource
import org.jetbrains.compose.resources.stringResource

/** A click plays or pauses, a long press shows options, and swiping changes the volume. */
@Composable
internal fun Artwork(ui: AudioPlayerUi, modifier: Modifier = Modifier) {
    val state = ui.controller.state
    val current by rememberUpdatedState(ui)
    Box(
        modifier
            .padding(horizontal = TubikSpacing.Page, vertical = TubikSpacing.Sm)
            .pointerInput(Unit) {
                detectTapGestures(
                    onLongPress = { current.host.open(AudioPlayerDestination.OPTIONS) },
                    onTap = { current.host.togglePlaying() },
                )
            }
            .pointerInput(Unit) {
                detectVerticalDragGestures(
                    onDragEnd = { current.volume.end() },
                    onDragCancel = { current.volume.end() },
                ) { _, down ->
                    current.volume.swipe(-down)
                }
            },
        Alignment.Center,
    ) {
        val artwork = state.artwork
        when {
            artwork != null ->
                Image(
                    artwork,
                    contentDescription = null,
                    modifier = Modifier.fillMaxSize().clip(RoundedCornerShape(8.dp)),
                    contentScale = ContentScale.Fit,
                )
            state.isLoadingArtwork -> CircularProgressIndicator()
            else ->
                Icon(
                    painterResource(Res.drawable.ic_audio),
                    contentDescription = null,
                    modifier = Modifier.size(96.dp),
                    tint = MaterialTheme.colorScheme.primary,
                )
        }
        ui.volume.shown?.let {
            val icon = if (it == 0) Res.drawable.ic_volume_off else Res.drawable.ic_volume_up
            LevelBar(it, it.toString(), icon, stringResource(Res.string.volume))
        }
        if (state.isMuted) OverloadMute(Modifier.align(Alignment.TopCenter))
    }
}

@Composable
internal fun OverloadMute(modifier: Modifier = Modifier, isUnavailable: Boolean = false) {
    Text(
        stringResource(
            if (isUnavailable) {
                Res.string.music_removal_unavailable_muted
            } else {
                Res.string.music_removal_overload_muted
            },
        ),
        modifier
            .padding(8.dp)
            .background(Scrim, RoundedCornerShape(4.dp))
            .padding(horizontal = 10.dp, vertical = 4.dp),
        color = Color.White,
        textAlign = TextAlign.Center,
        style = MaterialTheme.typography.labelMedium,
    )
}

/** A level that is being changed, in percent. */
@Composable
internal fun LevelBar(
    percent: Int,
    text: String,
    icon: DrawableResource,
    label: String,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier.background(Scrim, RoundedCornerShape(12.dp)).padding(8.dp),
        Arrangement.spacedBy(4.dp),
        Alignment.CenterHorizontally,
    ) {
        Text(
            text,
            Modifier.width(32.dp),
            color = Color.White,
            textAlign = TextAlign.Center,
            style = MaterialTheme.typography.labelMedium,
        )
        Box(
            Modifier.width(7.dp)
                .height(100.dp)
                .background(TubikScrims.TrackLight, RoundedCornerShape(4.dp)),
            Alignment.BottomCenter,
        ) {
            Box(
                Modifier.width(7.dp)
                    .height(percent.dp)
                    .background(Color.White, RoundedCornerShape(4.dp)),
            )
        }
        Icon(painterResource(icon), label, Modifier.size(24.dp), tint = Color.White)
    }
}
