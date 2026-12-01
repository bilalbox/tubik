package com.github.libretube.ui.video

import android.content.res.Configuration
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.systemBars
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.unit.Dp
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
