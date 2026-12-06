package com.github.libretube.desktop.player

import okhttp3.OkHttpClient
import org.bytedeco.javacv.FFmpegFrameGrabber

/** Opened FFmpeg grabbers for one [DesktopMediaItem]; [video] is null for audio-only. */
internal data class OpenedGrabbers(
    val video: FFmpegFrameGrabber?,
    val audio: FFmpegFrameGrabber,
    val videoStream: RangedHttpInputStream? = null,
    val audioStream: RangedHttpInputStream? = null,
)

/** Builds local or ranged-HTTP grabbers; audio-only items omit the video grabber. */
internal object DesktopGrabbers {
    const val STREAM_LENGTH_HINT = Int.MAX_VALUE - 8

    fun open(
        item: DesktopMediaItem,
        client: OkHttpClient,
        videoRecovery: StreamUrlRecovery? = null,
        audioRecovery: StreamUrlRecovery? = null,
    ): OpenedGrabbers {
        val localAudio = item.localAudio
        return if (localAudio != null) {
            OpenedGrabbers(
                video = item.localVideo?.let { FFmpegFrameGrabber(it) },
                audio = FFmpegFrameGrabber(localAudio),
            )
        } else {
            openRemote(item, client, videoRecovery, audioRecovery)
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
        val audio = FFmpegFrameGrabber(audioHttp, STREAM_LENGTH_HINT)
        val videoEp = item.video
        if (videoEp == null) {
            return OpenedGrabbers(video = null, audio = audio, audioStream = audioHttp)
        }
        val videoHttp = RangedHttpInputStream(videoEp, client = client, recovery = videoRecovery)
        return OpenedGrabbers(
            video = FFmpegFrameGrabber(videoHttp, STREAM_LENGTH_HINT),
            audio = audio,
            videoStream = videoHttp,
            audioStream = audioHttp,
        )
    }
}
