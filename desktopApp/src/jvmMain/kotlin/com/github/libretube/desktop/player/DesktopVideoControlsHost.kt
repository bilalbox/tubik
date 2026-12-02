package com.github.libretube.desktop.player

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.ImageBitmap
import com.github.libretube.shared.ui.controls.VideoAction
import com.github.libretube.shared.ui.controls.VideoControlsHost
import com.github.libretube.shared.ui.player.PlayerSheet
import com.github.libretube.util.PlayingQueue

/**
 * Maps shared control actions onto [DesktopPlayer]. Screen Pin stays unused (ADR-0006); PiP is
 * deferred to step 8.
 */
class DesktopVideoControlsHost(
    private val player: DesktopPlayer,
    private val seekMillis: () -> Long = { DEFAULT_SEEK_MS },
    private val onClose: () -> Unit,
    private val onPlayPrevious: () -> Unit,
    private val onPlayNext: () -> Unit,
    private val onToggleFullscreen: () -> Unit,
    private val onToggleTimeLeft: () -> Unit = {},
    private val onOpenSheet: (PlayerSheet) -> Unit,
) : VideoControlsHost {
    var playsNext by mutableStateOf(true)

    override fun seekTo(positionMillis: Long) = player.seekTo(positionMillis)

    override suspend fun preview(positionMillis: Long): ImageBitmap? = null

    override fun run(action: VideoAction) {
        when (action) {
            VideoAction.CLOSE -> onClose()
            VideoAction.TOGGLE_PLAYING -> togglePlaying()
            VideoAction.REWIND -> player.seekTo(player.positionMs - seekMillis())
            VideoAction.FORWARD -> player.seekTo(player.positionMs + seekMillis())
            VideoAction.PREVIOUS -> onPlayPrevious()
            VideoAction.NEXT -> onPlayNext()
            VideoAction.FULLSCREEN -> onToggleFullscreen()
            VideoAction.AUTOPLAY -> playsNext = !playsNext
            VideoAction.QUEUE -> onOpenSheet(PlayerSheet.QUEUE)
            VideoAction.OPTIONS -> onOpenSheet(PlayerSheet.MENU)
            VideoAction.TIME_LEFT -> onToggleTimeLeft()
            VideoAction.LIVE_EDGE -> player.seekTo(player.durationMs)
            else -> Unit // chapters / SponsorBlock / Screen Pin: later steps or ADR-0006
        }
    }

    private fun togglePlaying() {
        if (player.isPlaying) player.pause() else player.resume()
    }

    fun hasPrevious() = PlayingQueue.hasPrev()

    fun hasNext() = PlayingQueue.hasNext()

    companion object {
        const val DEFAULT_SEEK_MS = 10_000L
    }
}
