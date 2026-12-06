package com.github.libretube.desktop.player

import com.github.libretube.shared.ui.controls.VideoAction

private const val PercentDivisor = 10L

internal fun DesktopPlayerLayer.applyDesktopShortcut(
    shortcut: PlayerShortcut,
    preferredSpeed: Float,
    removesMusic: Boolean,
) {
    when (shortcut) {
        PlayerShortcut.TogglePlay -> controlsHost.run(VideoAction.TOGGLE_PLAYING)
        PlayerShortcut.SeekBack ->
            seekAsync(player.positionMs - DesktopVideoControlsHost.DEFAULT_SEEK_MS)
        PlayerShortcut.SeekForward ->
            seekAsync(player.positionMs + DesktopVideoControlsHost.DEFAULT_SEEK_MS)
        PlayerShortcut.VolumeUp ->
            player.setVolume(player.volume + DesktopPlayerShortcuts.VolumeStep)
        PlayerShortcut.VolumeDown ->
            player.setVolume(player.volume - DesktopPlayerShortcuts.VolumeStep)
        PlayerShortcut.ToggleFullscreen -> toggleFullscreen()
        PlayerShortcut.ToggleTheater -> toggleTheater()
        PlayerShortcut.ToggleMute -> player.toggleUserMute()
        PlayerShortcut.TogglePictureInPicture -> togglePictureInPicture()
        else -> applySpeedOrSeekShortcut(shortcut, preferredSpeed, removesMusic)
    }
}

private fun DesktopPlayerLayer.applySpeedOrSeekShortcut(
    shortcut: PlayerShortcut,
    preferredSpeed: Float,
    removesMusic: Boolean,
) {
    when (shortcut) {
        PlayerShortcut.SpeedUp ->
            playback.choosePreferredSpeed(
                DesktopPlayerShortcuts.steppedSpeed(preferredSpeed, up = true, removesMusic),
            )
        PlayerShortcut.SpeedDown ->
            playback.choosePreferredSpeed(
                DesktopPlayerShortcuts.steppedSpeed(preferredSpeed, up = false, removesMusic),
            )
        is PlayerShortcut.SeekPercent ->
            if (player.durationMs > 0L) {
                seekAsync((player.durationMs * shortcut.digit) / PercentDivisor)
            }
        else -> Unit
    }
}

/** Leaves Picture-in-Picture or fullscreen; false when in neither. */
internal fun DesktopPlayerLayer.exitOverlay(): Boolean =
    when {
        isPictureInPicture -> {
            exitPictureInPicture()
            true
        }
        isFullscreen -> {
            applyFullscreen(false)
            true
        }
        else -> false
    }

internal fun formatDesktopSpeed(speed: Float): String {
    val text = if (speed % 1f == 0f) speed.toInt().toString() else speed.toString()
    return "${text}×"
}
