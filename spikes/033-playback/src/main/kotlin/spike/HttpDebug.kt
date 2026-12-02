package spike

import org.bytedeco.ffmpeg.global.avcodec
import org.bytedeco.ffmpeg.global.avutil
import org.bytedeco.javacv.FFmpegFrameGrabber

fun main(args: Array<String>) {
    avutil.av_log_set_level(avutil.AV_LOG_ERROR)
    val r = resolve(args[0], 1080)
    println("resolved ${r.videoDesc} ua=${r.userAgent}")
    val s = RangedHttpInputStream(r.videoUrl, r.userAgent)
    println("length=${s.length}")
    val t0 = System.nanoTime()
    fun el() = "%.1fs".format((System.nanoTime() - t0) / 1e9)
    Thread {
        while (true) {
            Thread.sleep(5000)
            println("  [${el()}] requests=${s.requests} fetched=${s.bytesFetched / 1_000_000}MB")
        }
    }
        .apply { isDaemon = true }
        .start()
    val g = FFmpegFrameGrabber(s, Int.MAX_VALUE - 8)
    g.start()
    println("started at ${el()} requests=${s.requests}")
    var bytes = 0L
    while (bytes < args[1].toLong() * 1_000_000) {
        val p = g.grabPacket() ?: break
        bytes += p.size()
        avcodec.av_packet_unref(p)
    }
    println(
        "read ${bytes / 1_000_000}MB at ${el()} requests=${s.requests} fetched=${s.bytesFetched / 1_000_000}MB",
    )
    System.exit(0)
}
