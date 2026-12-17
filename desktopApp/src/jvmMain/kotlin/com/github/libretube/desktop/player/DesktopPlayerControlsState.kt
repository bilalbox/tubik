package com.github.libretube.desktop.player

import com.github.libretube.shared.ui.audio.PlayAction
import com.github.libretube.shared.ui.controls.ScreenPinState
import com.github.libretube.shared.ui.controls.VideoControlsState

/** What the video controls show for the layer's current item. */
internal fun DesktopPlayerLayer.controlsState(isMini: Boolean): VideoControlsState {
    val item = player.currentItem
    return VideoControlsState(
        title = item?.title.orEmpty(),
        playAction = playActionFor(item),
        positionMillis = player.positionMs,
        durationMillis = player.durationMs,
        shortenedMillis = null,
        hasPrevious = controlsHost.hasPrevious(),
        hasNext = controlsHost.hasNext(),
        seekSeconds = DesktopVideoControlsHost.DEFAULT_SEEK_MS / 1000L,
        playsNext = controlsHost.playsNext,
        screenPin = ScreenPinState.HIDDEN,
        isMuted = player.overloadMuted,
        isMusicRemovalUnavailable = player.musicRemovalUnavailable,
        isFullscreen = isFullscreen,
        isLoading = isOpen && item == null,
        isMini = isMini,
        isInPictureInPicture = isPictureInPicture,
        showsTimeLeft = showsTimeLeft,
        canSkipSegment = segments.canSkip,
        sponsorBlock = segments.skipEnabled,
        showLockButton = false,
        volume = player.volume,
        isUserMuted = player.userMuted,
        hasCaptions = options.captions.isNotEmpty(),
        speedLabel = formatDesktopSpeed(playback.speed.effective),
    )
}

private fun DesktopPlayerLayer.playActionFor(item: DesktopMediaItem?): PlayAction =
    when {
        item == null -> PlayAction.PLAY
        player.isPlaying -> PlayAction.PAUSE
        player.positionMs >= player.durationMs && player.durationMs > 0 -> PlayAction.RESTART
        else -> PlayAction.PLAY
    }
