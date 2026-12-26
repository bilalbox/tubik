package com.github.libretube.desktop.player

import androidx.compose.ui.graphics.ImageBitmap

/**
 * Playback engine seam used by [DesktopPlaybackCoordinator] and [DesktopVideoControlsHost]. Two
 * adapters satisfy it: [DesktopPlayer] in production and an in-memory fake in coordinator tests.
 */
@Suppress("TooManyFunctions") // Mirrors the cohesive playback-engine state and command surface.
interface DesktopPlaybackEngine : AutoCloseable {
    val currentItem: DesktopMediaItem?
    val positionMs: Long
    val durationMs: Long
    val isPlaying: Boolean
    val streamFailed: Boolean
    val overloadMuted: Boolean
    val musicRemovalUnavailable: Boolean
    val volume: Float
    val userMuted: Boolean
    val frame: ImageBitmap?

    fun play(item: DesktopMediaItem, startMs: Long = 0L)

    fun seekTo(positionMs: Long)

    fun pause()

    fun resume()

    fun stop()

    fun enableMusicRemoval(on: Boolean)

    fun chooseSpeed(speed: Float)

    fun setVolume(level: Float)

    fun toggleUserMute()
}
