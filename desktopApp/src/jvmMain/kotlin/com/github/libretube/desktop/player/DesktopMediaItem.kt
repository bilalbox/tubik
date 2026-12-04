package com.github.libretube.desktop.player

import com.github.libretube.api.obj.Subtitle
import java.io.File

/**
 * One queue item for [DesktopPlayer]: a local file pair (muxed or separate video+audio), a local
 * audio-only file, or a progressive HTTP pair (video+audio or audio-only).
 */
data class DesktopMediaItem(
    val id: String,
    val title: String = id,
    /** Local video file, or a muxed file when [localAudio] points at the same path. */
    val localVideo: File? = null,
    /** Local audio file; same as [localVideo] for muxed clips; alone for audio-only. */
    val localAudio: File? = null,
    val video: StreamEndpoint? = null,
    val audio: StreamEndpoint? = null,
    /** Channel Opt-Out for this item; stamped onto every [PcmChunk] at decode. */
    val channelOptOut: Boolean = false,
    val durationMs: Long = 0,
    val captions: List<Subtitle> = emptyList(),
) {
    init {
        require(localAudio != null || audio != null) {
            "item $id needs a local audio file or an audio endpoint"
        }
        require(localVideo == null || localAudio != null) {
            "item $id local video requires local audio"
        }
        require(video == null || audio != null) {
            "item $id video endpoint requires audio endpoint"
        }
    }

    /** True when there is no video file/endpoint; the player skips the video grabber. */
    val isAudioOnly: Boolean
        get() = localVideo == null && video == null

    companion object {
        /** Muxed local clip: both grabbers read [file]. */
        fun local(
            file: File,
            id: String = file.name,
            title: String = file.name,
            channelOptOut: Boolean = false,
            durationMs: Long = 0,
        ) =
            DesktopMediaItem(
                id = id,
                title = title,
                localVideo = file,
                localAudio = file,
                channelOptOut = channelOptOut,
                durationMs = durationMs,
            )

        /** Adaptive local pair from separate video-only and audio-only download files. */
        fun local(
            video: File,
            audio: File,
            id: String,
            title: String = id,
            channelOptOut: Boolean = false,
            durationMs: Long = 0,
        ) =
            DesktopMediaItem(
                id = id,
                title = title,
                localVideo = video,
                localAudio = audio,
                channelOptOut = channelOptOut,
                durationMs = durationMs,
            )

        /** Audio-only local file: no video grabber; surface stays empty. */
        fun localAudio(
            file: File,
            id: String,
            title: String = id,
            channelOptOut: Boolean = false,
            durationMs: Long = 0,
        ) =
            DesktopMediaItem(
                id = id,
                title = title,
                localAudio = file,
                channelOptOut = channelOptOut,
                durationMs = durationMs,
            )
    }
}
