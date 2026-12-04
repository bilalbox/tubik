package com.github.libretube.desktop.player

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asComposeImageBitmap
import com.github.libretube.player.MusicRemovalProcessorEngine
import com.github.libretube.player.PlaybackStreamResolver
import java.io.IOException
import java.nio.ByteBuffer
import java.nio.FloatBuffer
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong
import okhttp3.OkHttpClient
import org.bytedeco.ffmpeg.global.avutil
import org.bytedeco.javacv.FFmpegFrameGrabber

/**
 * Desktop item lifecycle: resolve (optional) → FFmpeg grabbers on [RangedHttpInputStream] or a
 * local file → [AudioPipeline] + [VideoDecoder]. Seek flushes without a Music Removal flip; pause
 * freezes the sink clock; end of item notifies [onItemEnded] (wire to PlayingQueue.getNext in step
 * 7).
 */
@Suppress("TooManyFunctions") // Public player surface plus decode/present workers stay cohesive.
class DesktopPlayer(
    private val engineFactory: () -> MusicRemovalProcessorEngine?,
    output: PcmSink = ClockOnlySink(),
    private val resolver: PlaybackStreamResolver? = null,
    private val client: OkHttpClient = RangedHttpInputStream.defaultClient,
    maxHeight: Int = DesktopStreamSelector.DEFAULT_MAX_HEIGHT,
    private val onItemEnded: (DesktopMediaItem) -> Unit = {},
) : AutoCloseable {
    private val volumeControl = DesktopVolume(output)
    private val sink = volumeControl.sink

    var maxHeight: Int = maxHeight
        private set

    val volume: Float
        get() = volumeControl.volume

    val userMuted: Boolean
        get() = volumeControl.userMuted

    fun setMaxHeight(height: Int) {
        maxHeight = height.coerceAtLeast(MIN_QUALITY_HEIGHT)
    }

    fun setVolume(level: Float) = volumeControl.setVolume(level)

    fun setUserMuted(muted: Boolean) = volumeControl.setUserMuted(muted)

    fun toggleUserMute() = volumeControl.toggleUserMute()

    var currentItem: DesktopMediaItem? by mutableStateOf(null)
        private set

    var frame: ImageBitmap? by mutableStateOf(null)
        private set

    var frameWidth by mutableIntStateOf(0)
        private set

    var frameHeight by mutableIntStateOf(0)
        private set

    var positionMs by mutableLongStateOf(0L)
        private set

    var durationMs by mutableLongStateOf(0L)
        private set

    var isPlaying by mutableStateOf(false)
        private set

    var overloadMuted by mutableStateOf(false)
        private set

    var musicRemoval by mutableStateOf(false)
        private set

    var effectiveSpeed by mutableFloatStateOf(1.0f)
        private set

    private var pipeline: AudioPipeline? = null
    private var decoder: VideoDecoder? = null
    private var displayed: VideoFrameSlot? = null
    private var videoGrabber: FFmpegFrameGrabber? = null
    private var audioGrabber: FFmpegFrameGrabber? = null
    private var videoStream: RangedHttpInputStream? = null
    private var audioStream: RangedHttpInputStream? = null
    private var videoScratch: ByteArray? = null

    private val session = AtomicLong(0)
    private val audioEnded = AtomicBoolean(true)
    private val videoEnded = AtomicBoolean(true)
    private val closed = AtomicBoolean(false)
    private val endNotified = AtomicBoolean(false)

    private val presenter =
        Thread({ presentLoop() }, "tubik-present").apply {
            isDaemon = true
            start()
        }

    init {
        avutil.av_log_set_level(avutil.AV_LOG_ERROR)
    }

    fun enableMusicRemoval(on: Boolean) {
        musicRemoval = on
        pipeline?.setMusicRemoval(on)
    }

    fun chooseSpeed(speed: Float) {
        pipeline?.setSpeed(speed)
        effectiveSpeed = pipeline?.effectiveSpeed ?: speed
    }

    fun pause() {
        sink.pause()
        isPlaying = false
    }

    fun resume() {
        if (currentItem == null) return
        sink.resume()
        isPlaying = true
    }

    fun play(item: DesktopMediaItem, startMs: Long = 0L) {
        check(!closed.get()) { "player closed" }
        stopItem(notifyEnded = false)
        startItem(item, startMs)
    }

    /** Resolves through [PlaybackStreamResolver] then plays progressive adaptive streams. */
    suspend fun playVideoId(videoId: String, channelOptOut: Boolean = false, startMs: Long = 0L) {
        val r = requireNotNull(resolver) { "no PlaybackStreamResolver" }.resolve(videoId)
        resolver.onVideoStarted(videoId)
        val adaptive =
            DesktopStreamSelector.choose(r, maxHeight)
                ?: error("no progressive streams for $videoId")
        val videoUrl =
            adaptive.video.url?.takeIf { it.isNotBlank() }
                ?: error("video url missing for $videoId")
        val audioUrl =
            adaptive.audio.url?.takeIf { it.isNotBlank() }
                ?: error("audio url missing for $videoId")
        val uaVideo = r.transportContext.resolveUserAgent(videoUrl)
        val uaAudio = r.transportContext.resolveUserAgent(audioUrl)
        play(
            DesktopMediaItem(
                id = videoId,
                title = r.streams.title,
                video = StreamEndpoint(videoUrl, uaVideo),
                audio = StreamEndpoint(audioUrl, uaAudio),
                channelOptOut = channelOptOut,
                durationMs = r.streams.duration * 1_000L,
                captions = adaptive.captions,
            ),
            startMs = startMs,
        )
    }

    fun seekTo(positionMs: Long) {
        val item = currentItem ?: return
        val target = positionMs.coerceIn(0L, durationMs.coerceAtLeast(0L))
        val sid = session.incrementAndGet()
        audioEnded.set(false)
        // Audio-only items never start a video worker; keep videoEnded true so EOS can fire.
        videoEnded.set(videoGrabber == null)
        endNotified.set(false)
        val sourceFrames = target * sink.rate / MS_PER_SECOND
        pipeline?.flushForSeek(sourceFrames)
        clearVideoReady()
        videoGrabber?.setTimestamp(target * US_PER_MS, true)
        audioGrabber?.setTimestamp(target * US_PER_MS, true)
        startWorkers(sid, item)
        if (!sink.isPaused) isPlaying = true
        this.positionMs = target
    }

    /** Stops the current item without tearing down the presenter; [play] can start another. */
    fun stop() {
        check(!closed.get()) { "player closed" }
        stopItem(notifyEnded = false)
        overloadMuted = false
        positionMs = 0L
        durationMs = 0L
        frameWidth = 0
        frameHeight = 0
    }

    private fun startItem(item: DesktopMediaItem, startMs: Long) {
        currentItem = item
        durationMs = item.durationMs
        positionMs = startMs
        endNotified.set(false)
        audioEnded.set(false)
        videoEnded.set(false)

        val pipe = AudioPipeline(sink, engineFactory, musicRemoval)
        pipeline = pipe
        pipe.setSpeed(effectiveSpeed)

        val opened = DesktopGrabbers.open(item, client)
        videoGrabber = opened.video
        audioGrabber = opened.audio
        videoStream = opened.videoStream
        audioStream = opened.audioStream
        val vg = opened.video
        val ag = opened.audio
        if (vg != null) {
            // Leave pixelFormat at JavaCV COLOR default (BGR24). Requesting AV_PIX_FMT_BGRA
            // has SEGVd on Windows inside ByteBuffer.get → Unsafe.copyMemory.
            vg.start()
        }
        ag.sampleRate = sink.rate
        ag.audioChannels = sink.channels
        ag.sampleFormat = avutil.AV_SAMPLE_FMT_FLT
        ag.start()

        if (item.durationMs <= 0) {
            val lengthUs = vg?.lengthInTime?.takeIf { it > 0 } ?: ag.lengthInTime
            durationMs = (lengthUs / US_PER_MS).coerceAtLeast(0L)
        }
        if (vg != null) {
            frameWidth = vg.imageWidth
            frameHeight = vg.imageHeight
            decoder = VideoDecoder(frameWidth.coerceAtLeast(1), frameHeight.coerceAtLeast(1))
        } else {
            frameWidth = 0
            frameHeight = 0
            frame = null
            decoder = null
            videoEnded.set(true)
        }

        if (startMs > 0) {
            val us = startMs * US_PER_MS
            vg?.setTimestamp(us, true)
            ag.setTimestamp(us, true)
            pipe.flushForSeek(startMs * sink.rate / MS_PER_SECOND)
        }

        val sid = session.incrementAndGet()
        startWorkers(sid, item)
        sink.resume()
        isPlaying = true
    }

    private fun startWorkers(sid: Long, item: DesktopMediaItem) {
        Thread({ decodeAudio(sid, item) }, "tubik-decode-audio").apply { isDaemon = true }.start()
        if (videoGrabber != null) {
            Thread({ decodeVideo(sid) }, "tubik-decode-video").apply { isDaemon = true }.start()
        }
    }

    @Suppress("CyclomaticComplexMethod") // Pause poll + grab + opt-out stamp is one decode path.
    private fun decodeAudio(sid: Long, item: DesktopMediaItem) {
        val grabber = audioGrabber ?: return
        val pipe = pipeline ?: return
        try {
            drainAudio(sid, item, grabber, pipe)
        } catch (_: InterruptedException) {
            Thread.currentThread().interrupt()
        } catch (e: IOException) {
            System.err.println("audio decode stopped: $e")
        } finally {
            if (session.get() == sid) {
                pipe.endOfStream()
                audioEnded.set(true)
                maybeNotifyEnded(item)
            }
        }
    }

    private data class AudioSample(val pcm: FloatArray, val frames: Int)

    private fun drainAudio(
        sid: Long,
        item: DesktopMediaItem,
        grabber: FFmpegFrameGrabber,
        pipe: AudioPipeline,
    ) {
        while (active(sid)) {
            waitIfPaused()
            if (!active(sid)) return
            val sample = nextAudioSample(grabber, sid) ?: return
            pipe.submit(PcmChunk(sample.pcm, sample.frames, item.channelOptOut))
        }
    }

    private fun nextAudioSample(grabber: FFmpegFrameGrabber, sid: Long): AudioSample? {
        var result: AudioSample? = null
        while (result == null && session.get() == sid) {
            val f = grabber.grabSamples() ?: break
            val src = f.samples?.getOrNull(0) as? FloatBuffer
            val n = src?.remaining()?.div(sink.channels) ?: 0
            if (src != null && n > 0) {
                val pcm = FloatArray(n * sink.channels)
                src.get(pcm)
                result = AudioSample(pcm, n)
            }
        }
        return result
    }

    private fun drainVideo(sid: Long, grabber: FFmpegFrameGrabber, dec: VideoDecoder) {
        while (active(sid)) {
            waitIfPaused()
            if (!active(sid)) return
            if (!offerNextFrame(grabber, dec, sid)) return
        }
    }

    @Suppress("CyclomaticComplexMethod") // Pause poll + BGRA copy into pooled slots is one path.
    private fun decodeVideo(sid: Long) {
        val grabber = videoGrabber ?: return
        val dec = decoder ?: return
        try {
            drainVideo(sid, grabber, dec)
        } catch (_: InterruptedException) {
            Thread.currentThread().interrupt()
        } catch (e: IOException) {
            System.err.println("video decode stopped: $e")
        } finally {
            if (session.get() == sid) {
                videoEnded.set(true)
                currentItem?.let { maybeNotifyEnded(it) }
            }
        }
    }

    private fun offerNextFrame(grabber: FFmpegFrameGrabber, dec: VideoDecoder, sid: Long): Boolean {
        val f = grabber.grabImage()
        val keepGoing =
            when {
                f == null -> false
                session.get() != sid -> false
                else -> {
                    val buf = f.image?.getOrNull(0) as? ByteBuffer
                    // Copy off the JavaCV buffer before takeFree() can block; holding a live
                    // Frame across a wait races with grabber teardown on session change.
                    val scratch = videoScratchFor(dec)
                    val pts = f.timestamp
                    val copied =
                        buf != null && copyFrameToBgra(f, buf, scratch, dec.width, dec.height)
                    if (!copied || session.get() != sid) {
                        true
                    } else {
                        val slot = dec.takeFree()
                        if (session.get() != sid) {
                            dec.recycle(slot)
                        } else {
                            System.arraycopy(scratch, 0, slot.bytes, 0, scratch.size)
                            slot.ptsUs = pts
                            dec.offerReady(slot)
                        }
                        true
                    }
                }
            }
        return keepGoing
    }

    private fun videoScratchFor(dec: VideoDecoder): ByteArray {
        val need = dec.height * dec.width * VideoDecoder.BYTES_PER_PIXEL
        val existing = videoScratch
        if (existing != null && existing.size == need) return existing
        return ByteArray(need).also { videoScratch = it }
    }

    private fun presentLoop() {
        while (!closed.get()) {
            try {
                presentOnce()
                Thread.sleep(PRESENT_IDLE_MS)
            } catch (_: InterruptedException) {
                Thread.currentThread().interrupt()
                return
            }
        }
    }

    private fun presentOnce() {
        val pipe = pipeline ?: return
        if (!isPlaying) return
        val clockFrames = pipe.clockFrames()
        positionMs = clockFrames * MS_PER_SECOND / sink.rate
        overloadMuted = pipe.overloadMuted
        effectiveSpeed = pipe.effectiveSpeed
        val dec = decoder
        if (dec != null) {
            val due = dec.pickDue(clockFrames * US_PER_SECOND / sink.rate)
            if (due != null) {
                dec.installPixels(due.slot)
                displayed?.let { dec.recycle(it) }
                displayed = due.slot
                frame = due.slot.bitmap.asComposeImageBitmap()
            }
        }
        maybeNotifyEnded(currentItem)
    }

    private fun maybeNotifyEnded(item: DesktopMediaItem?) {
        if (item == null) return
        val pipe = pipeline ?: return
        val ready =
            audioEnded.get() &&
                videoEnded.get() &&
                pipe.isDone &&
                endNotified.compareAndSet(false, true)
        if (ready) {
            isPlaying = false
            onItemEnded(item)
        }
    }

    private fun clearVideoReady() {
        val dec = decoder ?: return
        while (true) {
            val due = dec.pickDue(Long.MAX_VALUE) ?: break
            dec.recycle(due.slot)
        }
        displayed?.let {
            dec.recycle(it)
            displayed = null
        }
        frame = null
    }

    private fun stopItem(notifyEnded: Boolean) {
        val item = currentItem
        session.incrementAndGet()
        isPlaying = false
        stopGrabbersQuietly()
        videoGrabber = null
        audioGrabber = null
        videoStream?.close()
        audioStream?.close()
        videoStream = null
        audioStream = null
        clearVideoReady()
        decoder = null
        pipeline?.close()
        pipeline = null
        audioEnded.set(true)
        videoEnded.set(true)
        if (notifyEnded && item != null) {
            endNotified.set(false)
            maybeNotifyEnded(item)
        }
        currentItem = null
    }

    private fun stopGrabbersQuietly() {
        runCatching {
            videoGrabber?.stop()
            audioGrabber?.stop()
        }
        runCatching {
            videoGrabber?.release()
            audioGrabber?.release()
        }
    }

    private fun active(sid: Long) = session.get() == sid && !closed.get()

    private fun waitIfPaused() {
        while (sink.isPaused && !closed.get()) {
            Thread.sleep(PAUSE_POLL_MS)
        }
    }

    override fun close() {
        if (!closed.compareAndSet(false, true)) return
        stopItem(notifyEnded = false)
        sink.close()
        presenter.join(THREAD_JOIN_MS)
    }

    private companion object {
        const val US_PER_MS = 1_000L
        const val US_PER_SECOND = 1_000_000L
        const val MS_PER_SECOND = 1_000L
        const val PRESENT_IDLE_MS = 10L
        const val PAUSE_POLL_MS = 20L
        const val THREAD_JOIN_MS = 500L
        const val MIN_QUALITY_HEIGHT = 144
    }
}
