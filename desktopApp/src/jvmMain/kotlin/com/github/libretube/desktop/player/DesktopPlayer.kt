package com.github.libretube.desktop.player

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asComposeImageBitmap
import com.github.libretube.desktop.DesktopNatives
import com.github.libretube.player.MusicRemovalProcessorEngine
import com.github.libretube.player.PlaybackStreamResolver
import java.io.IOException
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong
import java.util.concurrent.locks.ReentrantLock
import kotlin.concurrent.withLock
import okhttp3.OkHttpClient
import org.bytedeco.ffmpeg.global.avutil
import org.bytedeco.javacv.FFmpegFrameGrabber

/**
 * Desktop item lifecycle: resolve (optional) → FFmpeg grabbers on [RangedHttpInputStream] or a
 * local file → [AudioPipeline] + [VideoDecoder]. Seek flushes without a Music Removal flip; pause
 * freezes the sink clock; end of item notifies [onItemEnded]. A stream connection lost for good
 * pauses instead and notifies [onItemFailed] once; [streamFailed] stays set until the next item.
 */
@Suppress("TooManyFunctions") // Public player surface plus decode/present workers stay cohesive.
class DesktopPlayer(
    private val engineFactory: () -> MusicRemovalProcessorEngine?,
    output: PcmSink = ClockOnlySink(),
    private val resolver: PlaybackStreamResolver? = null,
    private val client: OkHttpClient = RangedHttpInputStream.defaultClient,
    maxHeight: Int = DesktopStreamSelector.DEFAULT_MAX_HEIGHT,
    private val onItemEnded: (DesktopMediaItem) -> Unit = {},
    onItemFailed: (IOException) -> Unit = {},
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

    private val streamLoss = StreamLoss {
        pause()
        onItemFailed(it)
    }

    val streamFailed: Boolean
        get() = streamLoss.failed

    val musicRemovalUnavailable: Boolean
        get() = pipeline?.musicRemovalUnavailable == true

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
    private val bgrRowScratch = VideoRowScratch()
    private val engineLock = Any()
    private var sharedEngine: MusicRemovalProcessorEngine? = null
    private var engineAttempted = false

    private val session = AtomicLong(0)
    private val audioEnded = AtomicBoolean(true)
    private val videoEnded = AtomicBoolean(true)
    private val closed = AtomicBoolean(false)
    private val endNotified = AtomicBoolean(false)

    private val presentLock = ReentrantLock()
    private val presentWake = presentLock.newCondition()
    private var presenter: Thread? = null

    private fun ensurePresenterStarted() {
        presentLock.withLock {
            if (presenter != null || closed.get()) return
            presenter =
                Thread({ presentLoop() }, "tubik-present").apply {
                    isDaemon = true
                    start()
                }
        }
    }

    private fun wakePresenter() {
        presentLock.withLock { presentWake.signalAll() }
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
        wakePresenter()
    }

    fun resume() {
        if (currentItem == null) return
        sink.resume()
        isPlaying = true
        wakePresenter()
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
        wakePresenter()
    }

    /** Stops the current item without tearing down the presenter; [play] can start another. */
    fun stop() {
        check(!closed.get()) { "player closed" }
        stopItem(notifyEnded = false)
        sink.pause()
        overloadMuted = false
        positionMs = 0L
        durationMs = 0L
        frameWidth = 0
        frameHeight = 0
        wakePresenter()
    }

    private fun startItem(item: DesktopMediaItem, startMs: Long) {
        prepareRuntime()
        resetItemState(item, startMs)
        val pipe = AudioPipeline(sink, ::sharedOrCreateEngine, musicRemoval, ownsEngine = false)
        pipeline = pipe
        pipe.setSpeed(effectiveSpeed)

        val opened =
            DesktopGrabbers.open(
                item = item,
                client = client,
                videoRecovery =
                    createStreamRecovery(resolver, item.id, { maxHeight }, isVideo = true),
                audioRecovery =
                    createStreamRecovery(resolver, item.id, { maxHeight }, isVideo = false),
            )
        videoGrabber = opened.video
        audioGrabber = opened.audio
        videoStream = opened.videoStream
        audioStream = opened.audioStream
        startOpenedGrabbers(opened, sink)
        configureMediaGeometry(item, opened)

        if (startMs > 0) {
            val us = startMs * US_PER_MS
            opened.video?.setTimestamp(us, true)
            opened.audio.setTimestamp(us, true)
            pipe.flushForSeek(startMs * sink.rate / MS_PER_SECOND)
        }

        startWorkers(session.incrementAndGet(), item)
        sink.resume()
        isPlaying = true
        wakePresenter()
    }

    private fun prepareRuntime() {
        DesktopNatives.ensureReady()
        if (avLogConfigured.compareAndSet(false, true)) {
            avutil.av_log_set_level(avutil.AV_LOG_ERROR)
        }
        ensurePresenterStarted()
    }

    private fun resetItemState(item: DesktopMediaItem, startMs: Long) {
        currentItem = item
        durationMs = item.durationMs
        positionMs = startMs
        endNotified.set(false)
        audioEnded.set(false)
        videoEnded.set(false)
        streamLoss.reset()
    }

    private fun configureMediaGeometry(item: DesktopMediaItem, opened: OpenedGrabbers) {
        val vg = opened.video
        if (item.durationMs <= 0) {
            val lengthUs = vg?.lengthInTime?.takeIf { it > 0 } ?: opened.audio.lengthInTime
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
    }

    private fun startWorkers(sid: Long, item: DesktopMediaItem) {
        Thread({ decodeAudio(sid, item) }, "tubik-decode-audio").apply { isDaemon = true }.start()
        if (videoGrabber != null) {
            Thread({ decodeVideo(sid) }, "tubik-decode-video").apply { isDaemon = true }.start()
        }
    }

    private fun decodeAudio(sid: Long, item: DesktopMediaItem) {
        val grabber = audioGrabber ?: return
        val pipe = pipeline ?: return
        runWorker(sid, "audio", audioStream, audioEnded, pipe::endOfStream) {
            drainAudio(sid, item, grabber, pipe)
        }
    }

    private fun drainAudio(
        sid: Long,
        item: DesktopMediaItem,
        grabber: FFmpegFrameGrabber,
        pipe: AudioPipeline,
    ) {
        while (active(sid)) {
            waitIfPaused()
            if (!active(sid)) return
            val sample = grabNextAudioSample(grabber, sink.channels, session, sid) ?: return
            pipe.submit(PcmChunk(sample.pcm, sample.frames, item.channelOptOut))
        }
    }

    private fun drainVideo(sid: Long, grabber: FFmpegFrameGrabber, dec: VideoDecoder) {
        while (active(sid)) {
            waitIfPaused()
            if (!active(sid)) return
            val offered = offerNextVideoFrame(grabber, dec, bgrRowScratch, session, sid)
            if (!offered) return
        }
    }

    private fun decodeVideo(sid: Long) {
        val grabber = videoGrabber ?: return
        val dec = decoder ?: return
        runWorker(sid, "video", videoStream, videoEnded) { drainVideo(sid, grabber, dec) }
    }

    /** Runs one decode loop; a [stream] lost for good pauses the item instead of ending it. */
    private fun runWorker(
        sid: Long,
        label: String,
        stream: RangedHttpInputStream?,
        ended: AtomicBoolean,
        onEnd: () -> Unit = {},
        drain: () -> Unit,
    ) {
        try {
            drain()
        } catch (_: InterruptedException) {
            Thread.currentThread().interrupt()
        } catch (e: IOException) {
            System.err.println("$label decode stopped: $e")
        } finally {
            if (session.get() == sid && !streamLoss.check(label, stream)) {
                onEnd()
                ended.set(true)
                maybeNotifyEnded(currentItem)
            }
        }
    }

    private fun sharedOrCreateEngine(): MusicRemovalProcessorEngine? =
        synchronized(engineLock) {
            if (!engineAttempted) {
                engineAttempted = true
                sharedEngine = engineFactory()
            }
            sharedEngine
        }

    private fun presentLoop() {
        while (!closed.get()) {
            try {
                presentOnce()
                presentLock.withLock {
                    if (closed.get()) return
                    if (!isPlaying) {
                        presentWake.await()
                    } else {
                        presentWake.await(PRESENT_IDLE_MS, TimeUnit.MILLISECONDS)
                    }
                }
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
        stopGrabbersQuietly(videoGrabber, audioGrabber)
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

    private fun active(sid: Long) = session.get() == sid && !closed.get()

    private fun waitIfPaused() {
        while (sink.isPaused && !closed.get()) {
            Thread.sleep(PAUSE_POLL_MS)
        }
    }

    override fun close() {
        if (!closed.compareAndSet(false, true)) return
        wakePresenter()
        stopItem(notifyEnded = false)
        synchronized(engineLock) {
            sharedEngine?.close()
            sharedEngine = null
        }
        sink.close()
        presenter?.join(THREAD_JOIN_MS)
    }

    private companion object {
        val avLogConfigured = AtomicBoolean(false)
        const val US_PER_MS = 1_000L
        const val US_PER_SECOND = 1_000_000L
        const val MS_PER_SECOND = 1_000L
        const val PRESENT_IDLE_MS = 10L
        const val PAUSE_POLL_MS = 20L
        const val THREAD_JOIN_MS = 500L
        const val MIN_QUALITY_HEIGHT = 144
    }
}
