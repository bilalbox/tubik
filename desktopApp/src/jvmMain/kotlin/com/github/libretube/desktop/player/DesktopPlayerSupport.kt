package com.github.libretube.desktop.player

import com.github.libretube.desktop.DesktopNatives
import com.github.libretube.player.PlaybackStreamResolver
import java.nio.ByteBuffer
import java.nio.FloatBuffer
import java.util.concurrent.CompletableFuture
import java.util.concurrent.ExecutionException
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong
import kotlinx.coroutines.runBlocking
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

/** Opens grabbers for [item] with HTTP 403/410 URL recovery wired to [resolver]. */
internal fun openGrabbersWithRecovery(
    item: DesktopMediaItem,
    client: OkHttpClient,
    resolver: PlaybackStreamResolver?,
    choice: StreamChoice,
): OpenedGrabbers =
    DesktopGrabbers.open(
        item = item,
        client = client,
        videoRecovery = createStreamRecovery(resolver, item.id, choice, isVideo = true),
        audioRecovery = createStreamRecovery(resolver, item.id, choice, isVideo = false),
    )

/**
 * What picks a video's streams: the quality cap and the audio track. A refreshed URL must come from
 * the same choice, or it points into a different file than the bytes already read.
 */
internal class StreamChoice(val maxHeight: () -> Int, val audioTrackFor: (String) -> String?)

/** The audio track (`audioTrackId`) picked for one video; null is the video's original track. */
internal class AudioTrackChoice {
    @Volatile private var choice: Pair<String, String?>? = null

    fun choose(videoId: String, trackId: String?) {
        choice = videoId to trackId
    }

    /** The track picked for [videoId], or null for its original track. */
    fun idFor(videoId: String): String? = choice?.takeIf { it.first == videoId }?.second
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

/** Builds HTTP 403/410 stream URL recovery backed by [PlaybackStreamResolver]. */
internal fun createStreamRecovery(
    resolver: PlaybackStreamResolver?,
    videoId: String,
    choice: StreamChoice,
    isVideo: Boolean,
): StreamUrlRecovery? {
    val r = resolver ?: return null
    return StreamUrlRecovery { _, _ ->
        runCatching {
            val resolved = runBlocking { r.resolveFresh(videoId) }
            val track = choice.audioTrackFor(videoId)
            val adaptive = DesktopStreamSelector.choose(resolved, choice.maxHeight(), track)
            val url =
                if (isVideo) {
                    adaptive?.video?.url
                } else {
                    adaptive?.audio?.url ?: DesktopStreamSelector.chooseAudio(resolved, track)?.url
                }
            url?.takeIf { it.isNotBlank() }
                ?.let {
                    StreamEndpoint(it, resolved.transportContext.resolveUserAgent(it))
                }
        }
            .getOrNull()
    }
}

/** Resolves a video ID into progressive adaptive stream endpoints for [DesktopPlayer]. */
internal suspend fun resolveAdaptiveMediaItem(
    resolver: PlaybackStreamResolver,
    videoId: String,
    maxHeight: Int,
    channelOptOut: Boolean,
    audioTrackId: String? = null,
): DesktopMediaItem {
    val r = resolver.resolve(videoId)
    resolver.onVideoStarted(videoId)
    val adaptive =
        DesktopStreamSelector.choose(r, maxHeight, audioTrackId)
            ?: error("no progressive streams for $videoId")
    val videoUrl =
        adaptive.video.url?.takeIf { it.isNotBlank() } ?: error("video url missing for $videoId")
    val audioUrl =
        adaptive.audio.url?.takeIf { it.isNotBlank() } ?: error("audio url missing for $videoId")
    val uaVideo = r.transportContext.resolveUserAgent(videoUrl)
    val uaAudio = r.transportContext.resolveUserAgent(audioUrl)
    return DesktopMediaItem(
        id = videoId,
        title = r.streams.title,
        video = StreamEndpoint(videoUrl, uaVideo),
        audio = StreamEndpoint(audioUrl, uaAudio),
        channelOptOut = channelOptOut,
        durationMs = r.streams.duration * 1_000L,
        captions = adaptive.captions,
    )
}

/** Stops then releases [grabbers], ignoring failures of a grabber already torn down. */
internal fun stopGrabbersQuietly(vararg grabbers: FFmpegFrameGrabber?) {
    grabbers.forEach { g ->
        if (g != null) {
            val _ = runCatching { g.stop() }
            val _ = runCatching { g.release() }
        }
    }
}
