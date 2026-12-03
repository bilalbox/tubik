package com.github.libretube.desktop.player

import com.github.libretube.api.obj.Subtitle
import java.io.File

/**
 * One queue item for [DesktopPlayer]: a local file pair (muxed or separate video+audio) or a
 * progressive adaptive HTTP pair.
 */
data class DesktopMediaItem(
    val id: String,
    val title: String = id,
    /** Local video file, or a muxed file when [localAudio] points at the same path. */
    val localVideo: File? = null,
    /** Local audio file; same as [localVideo] for muxed clips. */
    val localAudio: File? = null,
    val video: StreamEndpoint? = null,
    val audio: StreamEndpoint? = null,
    /** Channel Opt-Out for this item; stamped onto every [PcmChunk] at decode. */
    val channelOptOut: Boolean = false,
    val durationMs: Long = 0,
    val captions: List<Subtitle> = emptyList(),
) {
    init {
        require(
            (localVideo != null && localAudio != null) || (video != null && audio != null),
        ) {
            "item $id needs local video+audio files or video+audio endpoints"
        }
    }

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
    }
}
