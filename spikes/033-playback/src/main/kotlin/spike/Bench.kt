package spike

import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.FloatBuffer
import org.bytedeco.ffmpeg.global.avutil
import org.bytedeco.javacv.FFmpegFrameGrabber
import org.bytedeco.javacv.Frame

/** FFmpeg reading through OkHttp in bounded ranges (FFmpeg's own HTTP client is throttled). */
fun grabber(url: String, ua: String) =
    FFmpegFrameGrabber(RangedHttpInputStream(url, ua), Int.MAX_VALUE - 8)

/** FFmpeg's own HTTP client, for comparison. */
fun nativeGrabber(url: String, ua: String) =
    FFmpegFrameGrabber(url).apply { setOption("user_agent", ua) }

/** Decode [seconds] of video (with conversion to BGRA, as a renderer needs) and report speed. */
private fun benchVideo(id: String, codec: String, height: Int, seconds: Int, threads: Int) {
    val r = resolve(id, height, codec)
    val g = grabber(r.videoUrl, r.userAgent)
    g.pixelFormat = avutil.AV_PIX_FMT_BGRA
    g.setVideoOption("threads", threads.toString())
    g.start()
    var frames = 0
    val t0 = System.nanoTime()
    var last = 0L
    while (true) {
        val f = g.grabImage() ?: break
        frames++
        last = f.timestamp
        if (last >= seconds * 1_000_000L) break
    }
    val wall = (System.nanoTime() - t0) / 1e9
    val media = last / 1e6
    g.stop()
    println(
        "VIDEO ${r.videoDesc} id=$id threads=$threads frames=$frames media=%.1fs wall=%.1fs speed=%.2fx"
            .format(media, wall, media / wall),
    )
}

/** Decode [seconds] of audio and run all of it through the real Music Removal DSP. */
private fun benchDsp(id: String, seconds: Int) {
    val r = resolve(id)
    val g = grabber(r.audioUrl, r.userAgent)
    g.sampleRate = 48_000
    g.audioChannels = 2
    g.sampleFormat = avutil.AV_SAMPLE_FMT_FLT
    g.start()
    val engine = createEngine()
    engine.configure(48_000, 2, 48_000, 2, true)
    val cap = 1 shl 16
    val inBuf = ByteBuffer.allocateDirect(cap * 8).order(ByteOrder.nativeOrder())
    val outBuf = ByteBuffer.allocateDirect(cap * 8).order(ByteOrder.nativeOrder())
    var decodeNs = 0L
    var dspNs = 0L
    var frames = 0L
    var muted = 0
    while (frames < seconds * 48_000L) {
        val t = System.nanoTime()
        val f: Frame = g.grabSamples() ?: break
        decodeNs += System.nanoTime() - t
        val src = f.samples[0] as FloatBuffer
        val n = src.remaining() / 2
        inBuf.clear()
        inBuf.asFloatBuffer().put(src)
        val t2 = System.nanoTime()
        val res = engine.processBuffer(inBuf, 0, n, true, outBuf, 0, cap, true, 1.5f)
        dspNs += System.nanoTime() - t2
        if (res.isMuted) muted++
        frames += n
    }
    g.stop()
    val latency = engine.latencySamples
    val modelRate = engine.sampleRate
    engine.close()
    val media = frames / 48_000.0
    println(
        "DSP ${r.audioDesc} id=$id media=%.1fs decode=%.1fx dsp=%.1fx latency=%d@%dHz mutedChunks=%d"
            .format(
                media,
                media / (decodeNs / 1e9),
                media / (dspNs / 1e9),
                latency,
                modelRate,
                muted,
            ),
    )
}

/** FFmpeg's own HTTP client: read [mb] MB of packets, then seek around. */
private fun benchHttp(id: String, mb: Int, native: Boolean) {
    val r = resolve(id, 1080)
    val g = if (native) nativeGrabber(r.videoUrl, r.userAgent) else grabber(r.videoUrl, r.userAgent)
    g.start()
    var bytes = 0L
    val t0 = System.nanoTime()
    while (bytes < mb * 1_000_000L) {
        val p = g.grabPacket() ?: break
        bytes += p.size()
        org.bytedeco.ffmpeg.global.avcodec.av_packet_unref(p)
    }
    val wall = (System.nanoTime() - t0) / 1e9
    println(
        "HTTP native=$native ${r.videoDesc} id=$id read=${bytes / 1_000_000}MB in %.1fs (%.1f MB/s)"
            .format(wall, bytes / 1e6 / wall),
    )
    val duration = r.durationS * 1_000_000L
    for (frac in listOf(0.9, 0.1, 0.5, 0.75, 0.25)) {
        val t = System.nanoTime()
        g.setTimestamp((duration * frac).toLong(), true)
        val f = g.grabImage()
        println(
            "SEEK to %.0f%% -> frame at %.1fs in %d ms"
                .format(
                    frac * 100,
                    (f?.timestamp ?: -1) / 1e6,
                    (System.nanoTime() - t) / 1_000_000,
                ),
        )
    }
    g.stop()
}

/** Cross-correlates speech in and out of the DSP to find its real delay (gate 5). */
private fun benchDelay(id: String, seconds: Int) {
    val r = resolve(id)
    val g = grabber(r.audioUrl, r.userAgent)
    g.sampleRate = 48_000
    g.audioChannels = 2
    g.sampleFormat = avutil.AV_SAMPLE_FMT_FLT
    g.start()
    val engine = createEngine()
    engine.configure(48_000, 2, 48_000, 2, true)
    val cap = 1 shl 16
    val inBuf = ByteBuffer.allocateDirect(cap * 8).order(ByteOrder.nativeOrder())
    val outBuf = ByteBuffer.allocateDirect(cap * 8).order(ByteOrder.nativeOrder())
    val total = seconds * 48_000
    val inMono = FloatArray(total)
    val outMono = FloatArray(total + cap)
    var inN = 0
    var outN = 0
    while (inN < total) {
        val f = g.grabSamples() ?: break
        val src = f.samples[0] as FloatBuffer
        val n = minOf(src.remaining() / 2, total - inN)
        val tmp = FloatArray(n * 2)
        src.get(tmp, 0, n * 2)
        for (i in 0 until n) inMono[inN + i] = (tmp[2 * i] + tmp[2 * i + 1]) / 2
        inBuf.clear()
        inBuf.asFloatBuffer().put(tmp)
        val res = engine.processBuffer(inBuf, 0, n, true, outBuf, 0, cap, true, 1.0f)
        val o = outBuf.asFloatBuffer()
        for (i in 0 until res.framesWritten) {
            if (outN < outMono.size) outMono[outN++] = (o.get(2 * i) + o.get(2 * i + 1)) / 2
        }
        inN += n
    }
    g.stop()
    val reported = engine.latencySamples * 1000.0 / engine.sampleRate
    engine.close()
    // Envelopes at 1 ms resolution, then the lag with the best correlation.
    fun env(x: FloatArray, n: Int) =
        FloatArray(n / 48) { k ->
            var e = 0f
            for (j in 0 until 48) e += kotlin.math.abs(x[k * 48 + j])
            e
        }
    val a = env(inMono, inN)
    val b = env(outMono, minOf(outN, inN))
    var best = 0
    var bestC = Double.NEGATIVE_INFINITY
    for (lag in 0..300) {
        var c = 0.0
        for (k in 0 until minOf(a.size, b.size - lag)) c += a[k].toDouble() * b[k + lag]
        if (c > bestC) {
            bestC = c
            best = lag
        }
    }
    println(
        "DELAY id=$id measured=${best}ms reported=%.0fms in=%d out=%d frames"
            .format(reported, inN, outN),
    )
}

fun main(args: Array<String>) {
    avutil.av_log_set_level(avutil.AV_LOG_ERROR)
    when (args.firstOrNull()) {
        "video" ->
            benchVideo(
                args[1],
                args[2],
                args[3].toInt(),
                args.getOrElse(4) { "20" }.toInt(),
                args.getOrElse(5) { "0" }.toInt(),
            )
        "delay" -> benchDelay(args[1], args.getOrElse(2) { "30" }.toInt())
        "dsp" -> benchDsp(args[1], args.getOrElse(2) { "60" }.toInt())
        "http" -> benchHttp(args[1], args.getOrElse(2) { "60" }.toInt(), native = false)
        "nativehttp" -> benchHttp(args[1], args.getOrElse(2) { "60" }.toInt(), native = true)
        else ->
            println(
                "usage: video <id> <codec> <height> [seconds] [threads] | dsp <id> [s] | http <id> [MB]",
            )
    }
}
