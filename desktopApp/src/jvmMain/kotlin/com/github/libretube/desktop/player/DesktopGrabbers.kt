package com.github.libretube.desktop.player

import com.github.libretube.player.parser.SabrClient
import okhttp3.OkHttpClient
import org.bytedeco.javacv.FFmpegFrameGrabber

/** Opened FFmpeg grabbers for one [DesktopMediaItem]; [video] is null for audio-only. */
internal data class OpenedGrabbers(
    val video: FFmpegFrameGrabber?,
    val audio: FFmpegFrameGrabber,
    val videoStream: ManagedMediaStream? = null,
    val audioStream: ManagedMediaStream? = null,
)

/** Builds local, ranged-HTTP, SABR, or HLS grabbers; audio-only items omit the video grabber. */
internal object DesktopGrabbers {
    const val STREAM_LENGTH_HINT = Int.MAX_VALUE - 8

    fun open(
        item: DesktopMediaItem,
        client: OkHttpClient,
        videoRecovery: StreamUrlRecovery? = null,
        audioRecovery: StreamUrlRecovery? = null,
    ): OpenedGrabbers {
        val localAudio = item.localAudio
        return when {
            localAudio != null ->
                OpenedGrabbers(
                    video = item.localVideo?.let { FFmpegFrameGrabber(it) },
                    audio = FFmpegFrameGrabber(localAudio),
                )
            item.sabr != null -> openSabr(item.sabr)
            item.hls != null -> openHls(item.hls, item.hlsVideo, item.durationMs)
            else -> openRemote(item, client, videoRecovery, audioRecovery)
        }
    }

    private fun openSabr(sabr: DesktopSabrSource): OpenedGrabbers {
        val sabrClient = SabrClient(sabr.manifest, sabr.transportContext)
        val audioStream = SabrInputStream(sabrClient, sabr.audio)
        val videoStream = sabr.video?.let { SabrInputStream(sabrClient, it) }
        var audio: FFmpegFrameGrabber? = null
        var opened: OpenedGrabbers? = null
        try {
            val ag = FFmpegFrameGrabber(audioStream, 0).also { audio = it }
            opened =
                OpenedGrabbers(
                    video = videoStream?.let { FFmpegFrameGrabber(it, 0) },
                    audio = ag,
                    videoStream = videoStream,
                    audioStream = audioStream,
                )
            return opened
        } finally {
            if (opened == null) {
                runCatching { videoStream?.close() }
                runCatching { audio?.release() }
                runCatching { audioStream.close() }
            }
        }
    }

    private fun openHls(
        audioEndpoint: StreamEndpoint,
        videoEndpoint: StreamEndpoint?,
        durationMs: Long,
    ): OpenedGrabbers {
        fun grabberOf(hls: StreamEndpoint): FFmpegFrameGrabber =
            FFmpegFrameGrabber(hls.url).apply {
                setOption("user_agent", hls.userAgent)
                setOption("reconnect", "1")
                setOption("reconnect_streamed", "1")
                setOption("reconnect_delay_max", "5")
            }

        var audio: FFmpegFrameGrabber? = null
        var opened: OpenedGrabbers? = null
        try {
            val ag = grabberOf(audioEndpoint).also { audio = it }
            val vg = videoEndpoint?.let(::grabberOf)
            opened =
                OpenedGrabbers(
                    video = vg,
                    audio = ag,
                    videoStream = vg?.let { HlsStream(it, durationMs) },
                    audioStream = HlsStream(ag, durationMs),
                )
            return opened
        } finally {
            if (opened == null) {
                runCatching { audio?.release() }
            }
        }
    }

    private fun openRemote(
        item: DesktopMediaItem,
        client: OkHttpClient,
        videoRecovery: StreamUrlRecovery?,
        audioRecovery: StreamUrlRecovery?,
    ): OpenedGrabbers {
        val audioEp = requireNotNull(item.audio)
        val audioHttp = RangedHttpInputStream(audioEp, client = client, recovery = audioRecovery)
        var audio: FFmpegFrameGrabber? = null
        var videoHttp: RangedHttpInputStream? = null
        var opened: OpenedGrabbers? = null
        try {
            val ag = FFmpegFrameGrabber(audioHttp, STREAM_LENGTH_HINT).also { audio = it }
            val videoEp = item.video
            opened =
                if (videoEp == null) {
                    OpenedGrabbers(video = null, audio = ag, audioStream = audioHttp)
                } else {
                    val vh =
                        RangedHttpInputStream(videoEp, client = client, recovery = videoRecovery)
                            .also { videoHttp = it }
                    OpenedGrabbers(
                        video = FFmpegFrameGrabber(vh, STREAM_LENGTH_HINT),
                        audio = ag,
                        videoStream = vh,
                        audioStream = audioHttp,
                    )
                }
            return opened
        } finally {
            if (opened == null) {
                runCatching { videoHttp?.close() }
                runCatching { audio?.release() }
                runCatching { audioHttp.close() }
            }
        }
    }
}
