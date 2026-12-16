package com.github.libretube.player

import androidx.annotation.OptIn
import androidx.media3.common.MimeTypes
import androidx.media3.common.util.UnstableApi
import androidx.media3.common.util.Util
import androidx.media3.exoplayer.audio.AudioSink
import androidx.media3.exoplayer.audio.AudioSink.AudioSinkConfig
import androidx.media3.exoplayer.audio.ForwardingAudioSink
import java.nio.ByteBuffer

/**
 * Applies the Music Removal back-pressure at the sink boundary.
 *
 * `DefaultAudioSink.processBuffers` (Media3 1.11.1) keeps calling its processors until the input
 * buffer is consumed or the track pushes back, so a processor that refuses input would hold the
 * playback thread, which also renders video and handles seeks. Declining the buffer here instead
 * makes the renderer retry it on its next pass, and no media is dropped.
 */
@OptIn(UnstableApi::class)
class MusicRemovalAudioSink(
    sink: AudioSink,
    private val processor: MusicRemovalAudioProcessor,
) : ForwardingAudioSink(sink) {
    private var inputBytesPerFrame = 0

    override fun configure(audioSinkConfig: AudioSinkConfig) {
        val format = audioSinkConfig.format
        inputBytesPerFrame =
            if (format.sampleMimeType == MimeTypes.AUDIO_RAW) {
                Util.getPcmFrameSize(format.pcmEncoding, format.channelCount)
            } else {
                0
            }
        super.configure(audioSinkConfig)
    }

    override fun handleBuffer(
        buffer: ByteBuffer,
        presentationTimeUs: Long,
        encodedAccessUnitCount: Int,
    ): Boolean {
        val frames = if (inputBytesPerFrame > 0) buffer.remaining() / inputBytesPerFrame else 0
        if (frames > 0 && processor.shouldDeferInput(frames)) return false
        return super.handleBuffer(buffer, presentationTimeUs, encodedAccessUnitCount)
    }
}
