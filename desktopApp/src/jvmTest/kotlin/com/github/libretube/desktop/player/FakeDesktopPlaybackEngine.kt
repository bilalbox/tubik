package com.github.libretube.desktop.player

import androidx.compose.ui.graphics.ImageBitmap

internal class FakeDesktopPlaybackEngine : DesktopPlaybackEngine {
    override var currentItem: DesktopMediaItem? = null
    override var positionMs: Long = 0L
    override var durationMs: Long = 0L
    override var isPlaying: Boolean = false
    override var streamFailed: Boolean = false
    override var overloadMuted: Boolean = false
    override var musicRemovalUnavailable: Boolean = false
    override var volume: Float = 1f
        private set

    override var userMuted: Boolean = false
    override val frame: ImageBitmap? = null

    var musicRemoval: Boolean = false
    var effectiveSpeed: Float = 1f
    var stopped: Boolean = false
    val played = mutableListOf<Pair<String, Long>>()
    val seeks = mutableListOf<Long>()

    /** Like the real engine, one that can't open an item is left with none. */
    @Volatile var playFailure: Exception? = null

    /** How often [playFailure] is thrown before items open again. */
    @Volatile var playFailuresLeft: Int = Int.MAX_VALUE

    @Volatile var beforePlay: () -> Unit = {}

    override fun play(item: DesktopMediaItem, startMs: Long, startPaused: Boolean) {
        beforePlay()
        playFailure
            ?.takeIf { playFailuresLeft > 0 }
            ?.let {
                playFailuresLeft--
                currentItem = null
                streamFailed = false
                throw it
            }
        currentItem = item
        positionMs = startMs
        durationMs = item.durationMs
        isPlaying = !startPaused
        streamFailed = false
        stopped = false
        played += item.id to startMs
    }

    var seekFailure: Exception? = null

    override fun seekTo(positionMs: Long) {
        seekFailure?.let { throw it }
        this.positionMs = positionMs
        seeks += positionMs
    }

    override fun pause() {
        isPlaying = false
    }

    override fun resume() {
        isPlaying = true
    }

    /** Runs before the engine stops, on its thread. */
    @Volatile var beforeStop: () -> Unit = {}

    override fun stop() {
        beforeStop()
        stopped = true
        isPlaying = false
        currentItem = null
    }

    override fun enableMusicRemoval(on: Boolean) {
        musicRemoval = on
    }

    override fun chooseSpeed(speed: Float) {
        effectiveSpeed = speed
    }

    override fun setVolume(level: Float) {
        volume = level.coerceIn(0f, 1f)
        userMuted = false
    }

    override fun toggleUserMute() {
        userMuted = !userMuted
    }

    override fun close() = stop()
}
