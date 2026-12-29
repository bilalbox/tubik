package com.github.libretube.desktop.player

import com.github.libretube.desktop.DesktopNatives
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.FloatBuffer
import java.util.concurrent.CompletableFuture
import java.util.concurrent.ExecutionException
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong
import okhttp3.OkHttpClient
import org.bytedeco.ffmpeg.global.avutil
import org.bytedeco.javacv.FFmpegFrameGrabber

private val avLogConfigured = AtomicBoolean(false)

/** Ensures desktop native libraries are ready and configures FFmpeg log level once. */
internal fun ensureDesktopMediaRuntime() {
    DesktopNatives.ensureReady()
    if (avLogConfigured.compareAndSet(false, true)) {
        avutil.av_log_set_level(avutil.AV_LOG_ERROR)
    }
}

/** Opens grabbers for [item] with HTTP 403/410 URL recovery from [recoveryFor]. */
internal fun openGrabbersWithRecovery(
    item: DesktopMediaItem,
    client: OkHttpClient,
    recoveryFor: (item: DesktopMediaItem, isVideo: Boolean) -> StreamUrlRecovery?,
): OpenedGrabbers =
    DesktopGrabbers.open(
        item = item,
        client = client,
        videoRecovery = recoveryFor(item, true),
        audioRecovery = recoveryFor(item, false),
    )

/** The audio track (`audioTrackId`) picked for one video; null is the video's original track. */
internal class AudioTrackChoice {
    @Volatile private var choice: Pair<String, String?>? = null

    fun choose(videoId: String, trackId: String?) {
        choice = videoId to trackId
    }

    /** The track picked for [videoId], or null for its original track. */
    fun idFor(videoId: String): String? = choice?.takeIf { it.first == videoId }?.second
}

/** The greatest height picked for one video; other videos start at [default]. */
internal class HeightChoice(private val default: () -> Int) {
    @Volatile private var choice: Pair<String, Int>? = null

    fun choose(videoId: String, height: Int) {
        choice = videoId to height.coerceAtLeast(MIN_QUALITY_HEIGHT)
    }

    fun maxFor(videoId: String): Int = choice?.takeIf { it.first == videoId }?.second ?: default()

    private companion object {
        const val MIN_QUALITY_HEIGHT = 144
    }
}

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

/** Stops then releases [grabbers], ignoring failures of a grabber already torn down. */
internal fun stopGrabbersQuietly(vararg grabbers: FFmpegFrameGrabber?) {
    grabbers.forEach { g ->
        if (g != null) {
            runCatching { g.stop() }
            runCatching { g.release() }
        }
    }
}

/** As the native DSP takes and returns its samples. */
internal fun directFloatBuffer(samples: Int): ByteBuffer =
    ByteBuffer.allocateDirect(samples * Float.SIZE_BYTES).order(ByteOrder.nativeOrder())
