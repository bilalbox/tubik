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
import java.io.IOException
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong
import java.util.concurrent.locks.ReentrantLock
import kotlin.concurrent.withLock
import okhttp3.OkHttpClient
import org.bytedeco.javacv.FFmpegFrameGrabber

/**
 * Desktop item lifecycle: FFmpeg grabbers on [RangedHttpInputStream] or a local file →
 * [AudioPipeline] + [VideoDecoder]. Seek flushes without a Music Removal flip; pause freezes the
 * sink clock; end of item notifies [onItemEnded]. A stream connection lost for good pauses instead
 * and notifies [onItemFailed] once, and so does a seek that fails; [streamFailed] stays set until
 * the next item.
 */
@Suppress("TooManyFunctions") // Public player surface plus decode/present workers stay cohesive.
class DesktopPlayer(
    private val engineFactory: () -> MusicRemovalProcessorEngine?,
    output: PcmSink = ClockOnlySink(),
    private val recoveryFor: (item: DesktopMediaItem, isVideo: Boolean) -> StreamUrlRecovery? =
        { _, _ ->
            null
        },
    private val client: OkHttpClient = RangedHttpInputStream.defaultClient,
    private val onItemEnded: (DesktopMediaItem) -> Unit = {},
    onItemFailed: (wasPlaying: Boolean) -> Unit = {},
) : DesktopPlaybackEngine {
    private val volumeControl = DesktopVolume(output)
    private val sink = volumeControl.sink

    override val volume: Float
        get() = volumeControl.volume

    override val userMuted: Boolean
        get() = volumeControl.userMuted

    override fun setVolume(level: Float) = volumeControl.setVolume(level)

    fun setUserMuted(muted: Boolean) = volumeControl.setUserMuted(muted)

    override fun toggleUserMute() = volumeControl.toggleUserMute()

    override var currentItem: DesktopMediaItem? by mutableStateOf(null)
        private set

    override var frame: ImageBitmap? by mutableStateOf(null)
        private set

    var frameWidth by mutableIntStateOf(0)
        private set

    var frameHeight by mutableIntStateOf(0)
        private set

    override var positionMs by mutableLongStateOf(0L)
        private set

    override var durationMs by mutableLongStateOf(0L)
        private set

    override var isPlaying by mutableStateOf(false)
        private set

    override var overloadMuted by mutableStateOf(false)
        private set

    private val streamLoss = StreamLoss {
        val wasPlaying = isPlaying
        pause()
        onItemFailed(wasPlaying)
    }

    override val streamFailed: Boolean
        get() = streamLoss.failed

    override val musicRemovalUnavailable: Boolean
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
    private var videoStream: ManagedMediaStream? = null
    private var audioStream: ManagedMediaStream? = null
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
    private var audioWorker: Thread? = null
    private var videoWorker: Thread? = null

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

    override fun enableMusicRemoval(on: Boolean) {
        musicRemoval = on
        pipeline?.setMusicRemoval(on)
    }

    override fun chooseSpeed(speed: Float) {
        pipeline?.setSpeed(speed)
        effectiveSpeed = pipeline?.effectiveSpeed ?: speed
    }

    override fun pause() {
        sink.pause()
        isPlaying = false
        wakePresenter()
    }

    override fun resume() {
        if (currentItem == null) return
        sink.resume()
        isPlaying = true
        wakePresenter()
    }

    override fun play(item: DesktopMediaItem, startMs: Long, startPaused: Boolean) {
        check(!closed.get()) { "player closed" }
        stopItem(notifyEnded = false)
        startItem(item, startMs, startPaused)
    }

    override fun seekTo(positionMs: Long) {
        val item = currentItem ?: return
        val target = positionMs.coerceIn(0L, durationMs.coerceAtLeast(0L))
        val sid = stopAndJoinWorkers()
        audioEnded.set(false)
        // Audio-only items never start a video worker; keep videoEnded true so EOS can fire.
        videoEnded.set(videoGrabber == null)
        endNotified.set(false)
        val sourceFrames = target * sink.rate / MS_PER_SECOND
        pipeline?.flushForSeek(sourceFrames)
        clearVideoReady()
        this.positionMs = target
        try {
            videoGrabber?.setTimestamp(target * US_PER_MS, true)
            audioGrabber?.setTimestamp(target * US_PER_MS, true)
        } catch (e: IOException) {
            // The workers are stopped and can't continue; playing again reopens at [target].
            streamLoss.report("seek", e)
            return
        }
        startWorkers(sid, item)
        if (!sink.isPaused) isPlaying = true
        wakePresenter()
    }

    /** Stops the current item without tearing down the presenter; [play] can start another. */
    override fun stop() {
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

    private fun startItem(item: DesktopMediaItem, startMs: Long, startPaused: Boolean) {
        var started = false
        try {
            ensureDesktopMediaRuntime()
            ensurePresenterStarted()
            resetItemState(item, startMs)
            val pipe = AudioPipeline(sink, ::sharedOrCreateEngine, musicRemoval, ownsEngine = false)
            pipeline = pipe
            pipe.setSpeed(effectiveSpeed)

            val opened = openGrabbersWithRecovery(item, client, recoveryFor)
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

            // Before the workers start, so that nothing is heard.
            if (startPaused) sink.pause()
            startWorkers(session.incrementAndGet(), item)
            if (!startPaused) sink.resume()
            isPlaying = !startPaused
            started = true
            wakePresenter()
        } finally {
            if (!started) stopItem(notifyEnded = false)
        }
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
        audioWorker =
            Thread({ decodeAudio(sid, item) }, "tubik-decode-audio")
                .apply { isDaemon = true }
                .also { it.start() }
        videoWorker =
            if (videoGrabber != null) {
                Thread({ decodeVideo(sid) }, "tubik-decode-video")
                    .apply { isDaemon = true }
                    .also { it.start() }
            } else {
                null
            }
    }

    private fun stopAndJoinWorkers(): Long {
        val sid = session.incrementAndGet()
        val aw = audioWorker
        val vw = videoWorker
        audioWorker = null
        videoWorker = null
        aw?.interrupt()
        vw?.interrupt()
        aw?.join(THREAD_JOIN_MS)
        vw?.join(THREAD_JOIN_MS)
        return sid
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
            waitIfPaused(sid)
            if (!active(sid)) return
            val sample = grabNextAudioSample(grabber, sink.channels, session, sid) ?: return
            pipe.submit(PcmChunk(sample.pcm, sample.frames, item.channelOptOut))
        }
    }

    private fun drainVideo(sid: Long, grabber: FFmpegFrameGrabber, dec: VideoDecoder) {
        while (active(sid)) {
            // While paused, one picture is still decoded, so that there is something to look at.
            if (frame != null || dec.readyCount() > 0) waitIfPaused(sid)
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
        stream: ManagedMediaStream?,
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
                    // A paused item still gets its first picture as soon as that is decoded.
                    val isSettled = frame != null || decoder == null
                    if (!isPlaying && isSettled) {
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
        if (!isPlaying) {
            if (frame == null) presentLock.withLock { present(Long.MAX_VALUE) }
            return
        }
        val clockFrames = pipe.clockFrames()
        positionMs = clockFrames * MS_PER_SECOND / sink.rate
        overloadMuted = pipe.overloadMuted
        effectiveSpeed = pipe.effectiveSpeed
        presentLock.withLock { present(clockFrames * US_PER_SECOND / sink.rate) }
        maybeNotifyEnded(currentItem)
    }

    /** Shows the newest picture due at [clockUs]. The caller holds [presentLock]. */
    private fun present(clockUs: Long) {
        val dec = decoder ?: return
        val due = dec.pickDue(clockUs) ?: return
        dec.installPixels(due.slot)
        displayed?.let { dec.recycle(it) }
        displayed = due.slot
        frame = due.slot.bitmap.asComposeImageBitmap()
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

    private fun clearVideoReady(clearDecoder: Boolean = false) {
        presentLock.withLock {
            val dec = decoder
            if (dec != null) {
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
            if (clearDecoder) decoder = null
        }
    }

    private fun stopItem(notifyEnded: Boolean) {
        val item = currentItem
        isPlaying = false
        stopAndJoinWorkers()
        stopGrabbersQuietly(videoGrabber, audioGrabber)
        videoGrabber = null
        audioGrabber = null
        videoStream?.close()
        audioStream?.close()
        videoStream = null
        audioStream = null
        clearVideoReady(clearDecoder = true)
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

    private fun waitIfPaused(sid: Long) {
        while (sink.isPaused && active(sid)) {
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
        const val US_PER_MS = 1_000L
        const val US_PER_SECOND = 1_000_000L
        const val MS_PER_SECOND = 1_000L
        const val PRESENT_IDLE_MS = 10L
        const val PAUSE_POLL_MS = 20L
        const val THREAD_JOIN_MS = 500L
    }
}
