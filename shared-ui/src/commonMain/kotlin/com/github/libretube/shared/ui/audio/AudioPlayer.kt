package com.github.libretube.shared.ui.audio

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.basicMarquee
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.github.libretube.shared.ui.resources.Res
import com.github.libretube.shared.ui.resources.ic_arrow_down
import com.github.libretube.shared.ui.resources.player_autoplay
import com.github.libretube.shared.ui.resources.tooltip_minimize
import org.jetbrains.compose.resources.painterResource
import org.jetbrains.compose.resources.stringResource

/** @param isWide whether the picture is next to the controls instead of above them */
@Composable
fun AudioPlayer(ui: AudioPlayerUi, isWide: Boolean, modifier: Modifier = Modifier) {
    Surface(modifier.fillMaxSize(), color = MaterialTheme.colorScheme.surfaceContainer) {
        Column {
            TopBar(ui)
            if (isWide) {
                Row(Modifier.weight(1f)) {
                    ArtworkArea(ui, Modifier.weight(1f).fillMaxHeight())
                    // there may be less room than the controls need
                    Column(Modifier.weight(1f).verticalScroll(rememberScrollState())) {
                        Controls(ui)
                    }
                }
            } else {
                ArtworkArea(ui, Modifier.weight(1f).fillMaxWidth())
                Controls(ui)
            }
        }
    }
}

/** The artwork, and what may be over it, which leaves the controls usable. */
@Composable
private fun ArtworkArea(ui: AudioPlayerUi, modifier: Modifier = Modifier) {
    Box(modifier) {
        Artwork(ui, Modifier.fillMaxSize())
        ui.overArtwork(Modifier.fillMaxSize())
    }
}

@Composable
private fun TopBar(ui: AudioPlayerUi) {
    Row(
        Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        IconButton({ ui.host.open(AudioPlayerDestination.MINI_PLAYER) }) {
            Icon(
                painterResource(Res.drawable.ic_arrow_down),
                stringResource(Res.string.tooltip_minimize),
            )
        }
        Spacer(Modifier.weight(1f))
        val label = stringResource(Res.string.player_autoplay)
        Switch(
            ui.controller.state.playsNext,
            ui.host::changePlaysNext,
            Modifier.semantics { contentDescription = label },
        )
    }
}

@Composable
private fun Controls(ui: AudioPlayerUi, modifier: Modifier = Modifier) {
    Column(modifier.fillMaxWidth(), Arrangement.spacedBy(12.dp)) {
        Titles(ui)
        TimeBar(ui)
        PlayButtons(ui)
        Destinations(ui)
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun Titles(ui: AudioPlayerUi) {
    val state = ui.controller.state
    Column(
        Modifier.fillMaxWidth().padding(horizontal = 20.dp),
        Arrangement.spacedBy(4.dp),
    ) {
        Text(
            state.title,
            Modifier.combinedClickable(onLongClick = { ui.host.copy(state.title) }, onClick = {})
                .basicMarquee(),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            style = MaterialTheme.typography.headlineSmall,
        )
        Text(
            state.uploader,
            Modifier.combinedClickable(
                    onClick = { ui.host.open(AudioPlayerDestination.CHANNEL) },
                )
                .basicMarquee(),
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            style = MaterialTheme.typography.titleMedium,
        )
    }
}
