package com.github.libretube.ui.video

import android.content.res.Configuration
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.systemBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.min
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.res.ResourcesCompat
import com.github.libretube.R
import com.github.libretube.extensions.togglePlayPauseState
import com.github.libretube.shared.ui.miniplayer.MiniPlayer
import com.github.libretube.shared.ui.miniplayer.MiniPlayerState
import com.github.libretube.shared.ui.miniplayer.PlayerFrame
import com.github.libretube.shared.ui.miniplayer.PlayerPicture
import com.github.libretube.ui.controllers.PlayerVideoPage

private const val Ratio = 16f / 9
private const val FullscreenPanelHeight = 0.6f
private val FullscreenPanelWidth = 480.dp

/** The video, what is below it, and related videos next to it if there is room for them. */
@Composable
internal fun VideoPlayerContent(layer: VideoPlayerLayer, screen: VideoScreen, bottom: Dp) {
    val isWide = LocalConfiguration.current.orientation == Configuration.ORIENTATION_LANDSCAPE
    val resources = LocalResources.current
    val fraction =
        if (isWide) {
            ResourcesCompat.getFloat(
                resources,
                R.dimen.landscape_player_constraint_width_percentage,
            )
        } else {
            1f
        }
    val top = WindowInsets.systemBars.asPaddingValues().calculateTopPadding()
    val host = remember(layer) { VideoFrameHost(layer) }
    val position = layer.session.position
    val isShown by remember(position) { derivedStateOf { position.progress == 0f } }
    Box(Modifier.fillMaxSize()) {
        Frame(layer, screen, host, bottom, fraction, top)
        Panel(screen.panels, isShown, PanelPlace(isWide, layer.fills, fraction, top))
    }
}

@Composable
private fun Frame(
    layer: VideoPlayerLayer,
    screen: VideoScreen,
    host: VideoFrameHost,
    bottom: Dp,
    fraction: Float,
    top: Dp,
) {
    PlayerFrame(
        layer.session.position,
        host,
        bottom,
        { FullVideo(screen.page, fraction, top) },
        {
            val controls = screen.view.controls.state
            MiniPlayer(
                MiniPlayerState(controls.title, screen.playAction, controls.isMuted),
                { layer.session.connection?.player?.togglePlayPauseState() },
                host::onClosed,
            ) {}
        },
        picture =
            PlayerPicture(fraction, top, layer.fills) {
                AndroidView({ screen.view }, Modifier.fillMaxSize())
            },
    )
}

/** Where a panel is, which never covers the video unless that fills the screen. */
private class PanelPlace(val isWide: Boolean, val fills: Boolean, val fraction: Float, val top: Dp)

@Composable
private fun Panel(panels: VideoPanels, isShown: Boolean, place: PanelPlace) {
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val modifier =
            when {
                place.fills && place.isWide ->
                    Modifier.align(Alignment.TopEnd)
                        .fillMaxHeight()
                        .width(min(maxWidth / 2, FullscreenPanelWidth))
                place.fills ->
                    Modifier.align(Alignment.BottomCenter)
                        .fillMaxWidth()
                        .fillMaxHeight(FullscreenPanelHeight)
                // instead of the related videos
                place.fraction < 1f ->
                    Modifier.align(Alignment.TopEnd)
                        .padding(top = place.top)
                        .fillMaxHeight()
                        .fillMaxWidth(1 - place.fraction)
                // below the video
                else -> Modifier.padding(top = place.top + maxWidth / Ratio).fillMaxSize()
            }
        panels.Content(isShown, modifier)
    }
}

@Composable
private fun FullVideo(page: PlayerVideoPage, fraction: Float, top: Dp) {
    val scroll = rememberScrollState()
    Row(
        Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background).padding(top = top),
    ) {
        Column(Modifier.fillMaxWidth(fraction)) {
            // the video is in front of this
            Spacer(Modifier.fillMaxWidth().aspectRatio(Ratio))
            Column(Modifier.verticalScroll(scroll).navigationBarsPadding()) {
                page.Page(showsRelated = fraction == 1f)
            }
        }
        if (fraction < 1f) Box(Modifier.fillMaxSize()) { page.Related() }
    }
}
