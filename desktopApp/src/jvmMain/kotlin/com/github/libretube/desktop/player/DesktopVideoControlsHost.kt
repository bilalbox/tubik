package com.github.libretube.desktop.player

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.ImageBitmap
import com.github.libretube.shared.ui.controls.VideoAction
import com.github.libretube.shared.ui.controls.VideoControlsHost
import com.github.libretube.shared.ui.player.PlayerSheet
import com.github.libretube.util.PlayingQueue

/** Callbacks the layer supplies for actions the host does not own. */
@Suppress("LongParameterList") // Mirrors the discrete VideoAction callbacks the layer owns.
class DesktopControlsCallbacks(
    val onClose: () -> Unit,
    val onPlayPrevious: () -> Unit,
    val onPlayNext: () -> Unit,
    val onToggleFullscreen: () -> Unit,
    val onToggleTimeLeft: () -> Unit = {},
    val onOpenSheet: (PlayerSheet) -> Unit,
    val onToggleSponsorBlock: () -> Unit = {},
    val onSkipSegment: () -> Unit = {},
)

/**
 * Maps shared control actions onto [DesktopPlayer]. Screen Pin stays unused (ADR-0006);
 * SponsorBlock Skip and caption sheets are wired through [DesktopControlsCallbacks].
 */
class DesktopVideoControlsHost(
    private val player: DesktopPlayer,
    private val callbacks: DesktopControlsCallbacks,
    private val seekMillis: () -> Long = { DEFAULT_SEEK_MS },
    private val onSeek: (Long) -> Unit = player::seekTo,
) : VideoControlsHost {
    var playsNext by mutableStateOf(true)

    override fun seekTo(positionMillis: Long) = onSeek(positionMillis)

    override fun setVolume(volume: Float) = player.setVolume(volume)

    override suspend fun preview(positionMillis: Long): ImageBitmap? = null

    @Suppress("CyclomaticComplexMethod") // One branch per VideoAction keeps the map flat.
    override fun run(action: VideoAction) {
        when (action) {
            VideoAction.CLOSE -> callbacks.onClose()
            VideoAction.TOGGLE_PLAYING -> togglePlaying()
            VideoAction.REWIND -> onSeek(player.positionMs - seekMillis())
            VideoAction.FORWARD -> onSeek(player.positionMs + seekMillis())
            VideoAction.PREVIOUS -> callbacks.onPlayPrevious()
            VideoAction.NEXT -> callbacks.onPlayNext()
            VideoAction.FULLSCREEN -> callbacks.onToggleFullscreen()
            VideoAction.AUTOPLAY -> playsNext = !playsNext
            VideoAction.QUEUE -> callbacks.onOpenSheet(PlayerSheet.QUEUE)
            VideoAction.OPTIONS -> callbacks.onOpenSheet(PlayerSheet.MENU)
            VideoAction.TIME_LEFT -> callbacks.onToggleTimeLeft()
            VideoAction.LIVE_EDGE -> onSeek(player.durationMs)
            VideoAction.SPONSOR_BLOCK -> callbacks.onToggleSponsorBlock()
            VideoAction.SKIP_SEGMENT -> callbacks.onSkipSegment()
            VideoAction.TOGGLE_MUTE -> player.toggleUserMute()
            VideoAction.CAPTIONS -> callbacks.onOpenSheet(PlayerSheet.CAPTIONS)
            VideoAction.SPEED -> callbacks.onOpenSheet(PlayerSheet.PLAYBACK)
            else -> Unit // chapters / Screen Pin: ADR-0006 or later
        }
    }

    private fun togglePlaying() {
        when {
            // A lost stream cannot resume; seeking to where it stopped plays it again.
            player.streamFailed -> onSeek(player.positionMs)
            player.isPlaying -> player.pause()
            else -> player.resume()
        }
    }

    fun hasPrevious() = PlayingQueue.hasPrev()

    fun hasNext() = PlayingQueue.hasNext()

    companion object {
        const val DEFAULT_SEEK_MS = 10_000L
    }
}
