package com.github.libretube.shared.ui.controls

import androidx.compose.ui.graphics.ImageBitmap
import com.github.libretube.shared.ui.audio.PlayAction

enum class ScreenPinState {
    /** Screen Pin is off. */
    HIDDEN,
    UNPINNED,
    PINNED,
}

/** What lies on the time bar, in milliseconds. */
data class TimeMarks(
    val segments: List<LongRange> = emptyList(),
    val chapters: List<Long> = emptyList(),
)

/**
 * @property durationMillis 0 while it isn't known
 * @property shortenedMillis the duration without the segments, if there are any
 * @property chapter null if the video has no chapters
 * @property sponsorBlock whether segments can be skipped, or null if there are none
 * @property seekSeconds how far the buttons rewind and forward, or null to have no such buttons
 * @property isMuted whether there is an Overload Mute
 * @property isMusicRemovalUnavailable whether that mute is because Music Removal could not start,
 *   rather than because the device is too slow
 */
data class VideoControlsState(
    val title: String = "",
    val playAction: PlayAction = PlayAction.PLAY,
    val positionMillis: Long = 0,
    val durationMillis: Long = 0,
    val shortenedMillis: Long? = null,
    val marks: TimeMarks = TimeMarks(),
    val chapter: String? = null,
    val isLive: Boolean = false,
    val showsTimeLeft: Boolean = false,
    val hasPrevious: Boolean = false,
    val hasNext: Boolean = false,
    val seekSeconds: Long? = null,
    val playsNext: Boolean = false,
    val sponsorBlock: Boolean? = null,
    val screenPin: ScreenPinState = ScreenPinState.HIDDEN,
    val isMuted: Boolean = false,
    val isMusicRemovalUnavailable: Boolean = false,
    val isFullscreen: Boolean = false,
    val avoidsCutout: Boolean = false,
    val canSkipSegment: Boolean = false,
    val isLoading: Boolean = false,
    val isFastForward: Boolean = false,
    val isMini: Boolean = false,
    val isInPictureInPicture: Boolean = false,
    val showLockButton: Boolean = true,
    val volume: Float? = null,
    val isUserMuted: Boolean = false,
    val hasCaptions: Boolean = false,
    val speedLabel: String? = null,
)

enum class VideoAction {
    CLOSE,
    TOGGLE_PLAYING,
    REWIND,
    FORWARD,
    PREVIOUS,
    NEXT,
    FULLSCREEN,
    AUTOPLAY,
    SPONSOR_BLOCK,
    SCREEN_PIN,
    QUEUE,
    OPTIONS,
    CHAPTERS,
    TIME_LEFT,
    LIVE_EDGE,
    SKIP_SEGMENT,
    TOGGLE_MUTE,
    CAPTIONS,
    SPEED,
}

interface VideoControlsHost {
    fun run(action: VideoAction)

    fun seekTo(positionMillis: Long)

    fun setVolume(volume: Float) = Unit

    /** A picture of the video, if there is one. */
    suspend fun preview(positionMillis: Long): ImageBitmap?
}

/** How the controls came to be shown or hidden. */
class ControlsListener(
    val onShownChanged: (isShown: Boolean) -> Unit = {},
    val onLockedChanged: (isLocked: Boolean) -> Unit = {},
)
