package com.github.libretube.shared.ui.player

/**
 * The player as the shared UI sees it. Reading a property in a composable follows its changes.
 *
 * Every speed has to go through the shared speed rules, which is why there is no way to set the
 * player's speed here other than choosing the Preferred Speed.
 */
interface PlaybackController {
    val speed: SpeedState

    /** In semitones. */
    val pitch: Float
    val skipsSilence: Boolean

    /** May play slower than [speed] because of Music Removal; see [SpeedState]. */
    fun choosePreferredSpeed(speed: Float)

    fun changePitch(semitones: Float)

    fun skipSilence(skip: Boolean)

    fun seekTo(positionMillis: Long)

    fun play(videoId: String)
}

/** Something that can be chosen, such as one of the audio tracks. */
data class PlayerChoice(val label: String, val isSelected: Boolean, val select: () -> Unit)

/** A subtitle/caption track available for transcript export. */
data class TranscriptTrack(val id: String, val label: String, val isActive: Boolean = false)

enum class ResizeMode {
    FIT,
    ZOOM,
    FILL,
}

/** What only the video player offers. Read each time a sheet is opened. */
interface VideoOptions {
    var resizeMode: ResizeMode
    val videoTitle: String

    /** The current quality, and whether it is automatic or limited. */
    val qualitySummary: String
    val qualities: List<PlayerChoice>
    val audioTracks: List<PlayerChoice>

    /** Without the choice of no captions. */
    val captions: List<PlayerChoice>
    val transcriptTracks: List<TranscriptTrack>
    val stats: VideoStats

    fun hideCaptions()

    fun copy(text: String)

    suspend fun loadTranscript(trackId: String, includeTimestamps: Boolean): String

    fun shareTranscript(title: String, text: String)
}

data class VideoStats(
    val videoId: String = "",
    val videoInfo: String = "",
    val videoQuality: String = "",
    val audioInfo: String = "",
)

interface SleepTimerControl {
    /** 0 if it isn't running. */
    val timeLeftMillis: Long

    fun start(minutes: Long)

    fun stop()
}
