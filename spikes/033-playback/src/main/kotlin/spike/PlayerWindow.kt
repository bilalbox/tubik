package spike

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asComposeImageBitmap
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Window
import androidx.compose.ui.window.application
import androidx.compose.ui.window.rememberWindowState
import java.io.File
import java.nio.ByteBuffer
import java.nio.FloatBuffer
import java.util.concurrent.ArrayBlockingQueue
import org.bytedeco.ffmpeg.global.avutil
import org.bytedeco.javacv.FFmpegFrameGrabber
import org.jetbrains.skia.Bitmap
import org.jetbrains.skia.ColorAlphaType
import org.jetbrains.skia.ColorType
import org.jetbrains.skia.ImageInfo

/** A sink with no device: plays nothing but keeps time, so video runs where audio can't. */
class ClockOnlySink(override val rate: Int = 48_000, override val channels: Int = 2) : PcmSink {
    private var written = 0L
    private var startNs = 0L
    private var base = 0L

    @Synchronized
    private fun played(): Long {
        if (startNs == 0L) return 0
        val p = base + ((System.nanoTime() - startNs) / 1e9 * rate).toLong()
        if (p >= written) {
            base = written
            startNs = System.nanoTime()
            return written
        }
        return p
    }

    override fun queuedFrames() = (written - played()).toInt()

    @Synchronized
    override fun write(samples: FloatArray, frames: Int) {
        if (startNs == 0L) startNs = System.nanoTime()
        written += frames
    }

    @Synchronized
    override fun flush() {
        written = played()
    }

    override fun playedFrames() = played()
}

/** A decoded picture waiting for its time. Slots are reused to avoid 8 MB allocations per frame. */
private class Slot(val bitmap: Bitmap, var bytes: ByteArray, var ptsUs: Long = 0)

private class Stats {
    @Volatile var shown = 0

    @Volatile var dropped = 0

    @Volatile var uploadNs = 0L
}

fun main(args: Array<String>) {
    avutil.av_log_set_level(avutil.AV_LOG_ERROR)
    val target = args.firstOrNull() ?: "aqz-KE-bpKQ"
    val maxHeight = args.getOrElse(1) { "1080" }.toInt()
    val local = File(target).takeIf { it.exists() }
    val (title, videoGrabber, audioGrabber) =
        if (local != null) {
            Triple(local.name, FFmpegFrameGrabber(local), FFmpegFrameGrabber(local))
        } else {
            val r = resolve(target, maxHeight)
            println("Playing ${r.title}: ${r.videoDesc} + ${r.audioDesc} (ua ${r.userAgent})")
            Triple(
                "${r.title} — ${r.videoDesc}",
                grabber(r.videoUrl, r.userAgent),
                grabber(r.audioUrl, r.userAgent),
            )
        }

    var musicRemoval by mutableStateOf(args.getOrNull(2) == "mr")
    val sink = runCatching {
        JavaSoundSink()
    }
        .onFailure { println("No audio device ($it); using a clock-only sink") }
        .getOrElse { ClockOnlySink() }
    val pipeline = AudioPipeline(sink, ::createEngine, musicRemoval)

    audioGrabber.sampleRate = 48_000
    audioGrabber.audioChannels = 2
    audioGrabber.sampleFormat = avutil.AV_SAMPLE_FMT_FLT
    audioGrabber.start()
    Thread(
            {
                while (true) {
                    val f = audioGrabber.grabSamples() ?: break
                    val src = f.samples[0] as FloatBuffer
                    val n = src.remaining() / 2
                    val pcm = FloatArray(n * 2)
                    src.get(pcm)
                    pipeline.submit(PcmChunk(pcm, n, optOut = false))
                }
                pipeline.endOfStream()
            },
            "decode-audio",
        )
        .apply { isDaemon = true }
        .start()

    videoGrabber.pixelFormat = avutil.AV_PIX_FMT_BGRA
    videoGrabber.start()
    val w = videoGrabber.imageWidth
    val h = videoGrabber.imageHeight
    val info = ImageInfo(w, h, ColorType.BGRA_8888, ColorAlphaType.OPAQUE)
    val free = ArrayBlockingQueue<Slot>(4)
    val ready = ArrayBlockingQueue<Slot>(4)
    repeat(4) { free.put(Slot(Bitmap().apply { allocPixels(info) }, ByteArray(w * h * 4))) }
    Thread(
            {
                while (true) {
                    val f = videoGrabber.grabImage() ?: break
                    val slot = free.take()
                    val buf = f.image[0] as ByteBuffer
                    val stride = f.imageStride // bytes per row for a BGRA ByteBuffer
                    if (stride == w * 4) {
                        buf.get(0, slot.bytes, 0, w * h * 4)
                    } else {
                        for (y in 0 until h) buf.get(y * stride, slot.bytes, y * w * 4, w * 4)
                    }
                    slot.ptsUs = f.timestamp
                    ready.put(slot)
                }
            },
            "decode-video",
        )
        .apply { isDaemon = true }
        .start()

    val stats = Stats()
    Thread(
            {
                while (true) {
                    Thread.sleep(5000)
                    val clockS = pipeline.clockFrames() / 48_000.0
                    println(
                        "t=%.1fs shown=%d dropped=%d upload=%.1fms/frame mr=%s muted=%s silence=%dms"
                            .format(
                                clockS,
                                stats.shown,
                                stats.dropped,
                                if (stats.shown > 0) stats.uploadNs / 1e6 / stats.shown else 0.0,
                                musicRemoval,
                                pipeline.overloadMuted,
                                pipeline.silenceFramesWritten / 48,
                            ),
                    )
                }
            },
            "stats",
        )
        .apply { isDaemon = true }
        .start()

    application {
        Window(
            onCloseRequest = {
                pipeline.close()
                exitApplication()
            },
            title = "Tubik playback spike — $title",
            state = rememberWindowState(width = 1280.dp, height = 800.dp),
        ) {
            var current by remember { mutableStateOf<Slot?>(null) }
            var tick by remember { mutableLongStateOf(0L) }
            LaunchedEffect(Unit) {
                while (true) {
                    withFrameNanos {}
                    val clockUs = pipeline.clockFrames() * 1_000_000L / 48_000
                    var next: Slot? = null
                    // Show the newest frame that is due; drop the ones it replaces.
                    while (true) {
                        val head = ready.peek() ?: break
                        if (head.ptsUs > clockUs) break
                        ready.poll()
                        next?.let {
                            stats.dropped++
                            free.put(it)
                        }
                        next = head
                    }
                    if (next != null) {
                        val t = System.nanoTime()
                        next.bitmap.installPixels(info, next.bytes, w * 4)
                        stats.uploadNs += System.nanoTime() - t
                        stats.shown++
                        current?.let { free.put(it) }
                        current = next
                        tick++
                    }
                }
            }
            MaterialTheme(darkColorScheme()) {
                Box(Modifier.fillMaxSize().background(Color.Black)) {
                    Canvas(Modifier.fillMaxSize()) {
                        tick // redraw on every new frame
                        val slot = current ?: return@Canvas
                        val scale = minOf(size.width / w, size.height / h)
                        val dw = (w * scale).toInt()
                        val dh = (h * scale).toInt()
                        drawImage(
                            slot.bitmap.asComposeImageBitmap(),
                            dstOffset =
                                IntOffset(
                                    ((size.width - dw) / 2).toInt(),
                                    ((size.height - dh) / 2).toInt(),
                                ),
                            dstSize = IntSize(dw, dh),
                        )
                    }
                    // Shared-UI style controls drawn over the video (gate 1).
                    Column(
                        Modifier.align(Alignment.BottomCenter)
                            .fillMaxWidth()
                            .background(Color.Black.copy(alpha = 0.55f))
                            .padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text("Music Removal", color = Color.White)
                            Switch(
                                musicRemoval,
                                {
                                    musicRemoval = it
                                    pipeline.setMusicRemoval(it)
                                },
                                Modifier.padding(start = 12.dp),
                            )
                            if (musicRemoval && pipeline.overloadMuted) {
                                Text(
                                    "  Overload Mute — audio is silent",
                                    color = Color(0xFFFFB4AB),
                                )
                            }
                        }
                        Text(
                            "frame ${tick} · clock %.1fs".format(pipeline.clockFrames() / 48_000.0),
                            color = Color.White,
                        )
                    }
                }
            }
        }
    }
}
