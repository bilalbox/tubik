package com.github.libretube.desktop.player

import com.github.libretube.api.obj.Subtitle
import java.io.File

/** One queue item for [DesktopPlayer]: a local file or progressive adaptive HTTP pair. */
data class DesktopMediaItem(
    val id: String,
    val title: String = id,
    val localFile: File? = null,
    val video: StreamEndpoint? = null,
    val audio: StreamEndpoint? = null,
    /** Channel Opt-Out for this item; stamped onto every [PcmChunk] at decode. */
    val channelOptOut: Boolean = false,
    val durationMs: Long = 0,
    val captions: List<Subtitle> = emptyList(),
) {
    init {
        require(localFile != null || (video != null && audio != null)) {
            "item $id needs a local file or video+audio endpoints"
        }
    }

    companion object {
        fun local(
            file: File,
            id: String = file.name,
            channelOptOut: Boolean = false,
            durationMs: Long = 0,
        ) =
            DesktopMediaItem(
                id = id,
                title = file.name,
                localFile = file,
                channelOptOut = channelOptOut,
                durationMs = durationMs,
            )
    }
}
