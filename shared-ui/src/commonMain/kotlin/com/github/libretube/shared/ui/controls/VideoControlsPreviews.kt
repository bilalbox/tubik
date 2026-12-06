// Previews are only called by the generated screenshot tests; detekt recognizes @Preview itself but
// not multi-preview annotations.
@file:Suppress("UnusedPrivateFunction")

package com.github.libretube.shared.ui.controls

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.tooling.preview.Preview
import com.github.libretube.shared.ui.audio.PlayAction
import com.github.libretube.shared.ui.audio.VolumeSwipe
import com.github.libretube.shared.ui.theme.TubikTheme

private const val Minute = 60_000L
private const val Dragged = 9 * Minute
private const val Half = 0.5f
private const val SeekSeconds = 10L

@Preview(name = "portrait", widthDp = 411, heightDp = 231)
@Preview(name = "largeFont", widthDp = 411, heightDp = 231, fontScale = 2f)
@Preview(name = "landscape", widthDp = 800, heightDp = 360)
@Preview(name = "tablet", widthDp = 1000, heightDp = 600)
internal annotation class PreviewVideos

private object PreviewHost : VideoControlsHost {
    override fun run(action: VideoAction) = Unit

    override fun seekTo(positionMillis: Long) = Unit

    override suspend fun preview(positionMillis: Long): ImageBitmap? = null
}

private object PreviewBrightness : Brightness {
    override var value = Half

    override fun reset() = Unit
}

private val Playing =
    VideoControlsState(
        title = "How rockets land",
        playAction = PlayAction.PAUSE,
        positionMillis = Minute,
        durationMillis = 10 * Minute,
        shortenedMillis = 9 * Minute,
        marks = TimeMarks(listOf(5 * Minute..6 * Minute), listOf(0, 3 * Minute, 8 * Minute)),
        chapter = "Introduction",
        hasPrevious = true,
        hasNext = true,
        playsNext = true,
        sponsorBlock = true,
        screenPin = ScreenPinState.PINNED,
        isFullscreen = true,
    )

@Composable
private fun Controls(state: VideoControlsState, setUp: VideoControlsUi.() -> Unit = {}) {
    val scope = rememberCoroutineScope()
    val ui = remember {
        val controller = VideoControlsController(scope).apply { update { state } }
        val volume = VolumeSwipe({ true }, { Half }, {})
        val gestures = GestureFeedback(scope, volume, BrightnessSwipe(PreviewBrightness) { 1f })
        controller.enable(true)
        VideoControlsUi(controller, gestures, null, PreviewHost) { SeekSeconds }
            .apply {
                controller.showPermanently()
                setUp()
            }
    }
    TubikTheme(darkTheme = true) {
        Box(Modifier.background(Color.DarkGray)) { VideoControls(ui) }
    }
}

@PreviewVideos @Composable private fun VideoControlsPreview() = Controls(Playing)

@PreviewVideos
@Composable
private fun VideoControlsOverloadMutePreview() =
    Controls(
        Playing.copy(
            isMuted = true,
            seekSeconds = SeekSeconds,
            isFullscreen = false,
            canSkipSegment = true,
            screenPin = ScreenPinState.UNPINNED,
        ),
    )

@PreviewVideos
@Composable
private fun VideoControlsMusicRemovalUnavailablePreview() =
    Controls(Playing.copy(isMuted = true, isMusicRemovalUnavailable = true)) { controller.hide() }

@PreviewVideos
@Composable
private fun VideoControlsLockedPreview() = Controls(Playing) { controller.toggleLock() }

@PreviewVideos
@Composable
private fun VideoControlsDragPreview() = Controls(Playing) { controller.drag.move(Dragged) }

@PreviewVideos
@Composable
private fun VideoControlsHiddenPreview() =
    Controls(Playing.copy(isMuted = true)) {
        controller.hide()
        feedback.volume.swipe(0f)
        feedback.brightness.swipe(1f)
    }
