package com.github.libretube.desktop.player

import com.github.libretube.player.PlaybackStreamResolver
import java.nio.ByteBuffer
import java.nio.FloatBuffer
import java.util.concurrent.CompletableFuture
import java.util.concurrent.ExecutionException
import java.util.concurrent.atomic.AtomicLong
import kotlinx.coroutines.runBlocking
import org.bytedeco.ffmpeg.global.avutil
import org.bytedeco.javacv.FFmpegFrameGrabber

internal data class DecodedAudioSample(val pcm: FloatArray, val frames: Int)

internal class VideoRowScratch {
    private var bytes: ByteArray? = null

    fun bufferFor(width: Int): ByteArray {
        val need = width * BGR_CHANNELS
        val existing = bytes
        if (existing != null && existing.size == need) return existing
        return ByteArray(need).also { bytes = it }
    }

    private companion object {
        const val BGR_CHANNELS = 3
    }
}

internal fun grabNextAudioSample(
    grabber: FFmpegFrameGrabber,
    channels: Int,
    session: AtomicLong,
    sid: Long,
): DecodedAudioSample? {
    var result: DecodedAudioSample? = null
    while (result == null && session.get() == sid) {
        val f = grabber.grabSamples() ?: break
        val src = f.samples?.getOrNull(0) as? FloatBuffer
        val n = src?.remaining()?.div(channels) ?: 0
        if (src != null && n > 0) {
            val pcm = FloatArray(n * channels)
            src.get(pcm)
            result = DecodedAudioSample(pcm, n)
        }
    }
    return result
}

internal fun offerNextVideoFrame(
    grabber: FFmpegFrameGrabber,
    dec: VideoDecoder,
    scratch: VideoRowScratch,
    session: AtomicLong,
    sid: Long,
): Boolean {
    val slot = dec.takeFree()
    val f = if (session.get() == sid) grabber.grabImage() else null
    var keepGoing = false
    if (f != null && session.get() == sid) {
        val buf = f.image?.getOrNull(0) as? ByteBuffer
        val copied =
            buf != null &&
                copyFrameToBgra(
                    f,
                    buf,
                    slot.bytes,
                    dec.width,
                    dec.height,
                    scratch.bufferFor(dec.width),
                )
        if (copied && session.get() == sid) {
            slot.ptsUs = f.timestamp
            dec.offerReady(slot)
            return true
        }
        keepGoing = session.get() == sid
    }
    dec.recycle(slot)
    return keepGoing
}

/** Starts the audio (and optional parallel video) grabbers with the sink's PCM format. */
internal fun startOpenedGrabbers(opened: OpenedGrabbers, sink: PcmSink) {
    val vg = opened.video
    val ag = opened.audio
    ag.sampleRate = sink.rate
    ag.audioChannels = sink.channels
    ag.sampleFormat = avutil.AV_SAMPLE_FMT_FLT
    if (vg != null) {
        // Leave pixelFormat at JavaCV COLOR default (BGR24). Requesting AV_PIX_FMT_BGRA
        // has SEGVd on Windows inside ByteBuffer.get → Unsafe.copyMemory.
        val videoStart = CompletableFuture.runAsync { vg.start() }
        try {
            ag.start()
            videoStart.get()
        } catch (e: ExecutionException) {
            throw (e.cause ?: e)
        }
    } else {
        ag.start()
    }
}

/** Builds HTTP 403/410 stream URL recovery backed by [PlaybackStreamResolver]. */
internal fun createStreamRecovery(
    resolver: PlaybackStreamResolver?,
    videoId: String,
    maxHeight: () -> Int,
    isVideo: Boolean,
): StreamUrlRecovery? {
    val r = resolver ?: return null
    return StreamUrlRecovery { _, _ ->
        runCatching {
            val resolved = runBlocking { r.resolve(videoId) }
            val adaptive = DesktopStreamSelector.choose(resolved, maxHeight())
            val url =
                if (isVideo) {
                    adaptive?.video?.url
                } else {
                    adaptive?.audio?.url ?: DesktopStreamSelector.chooseAudio(resolved)?.url
                }
            url?.takeIf { it.isNotBlank() }
                ?.let {
                    StreamEndpoint(it, resolved.transportContext.resolveUserAgent(it))
                }
        }
            .getOrNull()
    }
}

/** Stops then releases [grabbers], ignoring failures of a grabber already torn down. */
internal fun stopGrabbersQuietly(vararg grabbers: FFmpegFrameGrabber?) {
    runCatching { grabbers.forEach { it?.stop() } }
    runCatching { grabbers.forEach { it?.release() } }
}
