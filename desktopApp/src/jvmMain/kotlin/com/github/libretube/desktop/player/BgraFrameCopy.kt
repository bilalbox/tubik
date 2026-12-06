package com.github.libretube.desktop.player

import java.nio.BufferUnderflowException
import java.nio.ByteBuffer
import org.bytedeco.javacv.Frame

/**
 * Copies one video frame into packed BGRA [dest].
 *
 * Source is expected to be **BGR24** from [org.bytedeco.javacv.FFmpegFrameGrabber] (JavaCV's
 * default COLOR pixel format). We deliberately avoid requesting `AV_PIX_FMT_BGRA` from FFmpeg: on
 * Windows that path has produced JVM SEGVs in `Unsafe.copyMemory` while reading JavaCV's
 * DirectByteBuffer (see hs_err `StubRoutines::jlong_disjoint_arraycopy` from `copyBgraFrame`).
 *
 * Never calls [ByteBuffer.clear] on the JavaCV buffer — that expands [ByteBuffer.limit] to
 * [ByteBuffer.capacity], which can extend past the bytes FFmpeg actually allocated.
 */
internal fun copyFrameToBgra(
    frame: Frame,
    buf: ByteBuffer,
    dest: ByteArray,
    width: Int,
    height: Int,
    rowScratch: ByteArray? = null,
): Boolean {
    val channels = 3
    val rowBgr = width * channels
    val rowBgra = width * VideoDecoder.BYTES_PER_PIXEL
    val stride = frame.imageStride
    val need = (height - 1L) * stride + rowBgr
    val geometryOk =
        width > 0 &&
            height > 0 &&
            frame.imageWidth == width &&
            frame.imageHeight == height &&
            stride >= rowBgr &&
            dest.size >= height * rowBgra &&
            need <= Int.MAX_VALUE &&
            buf.limit() >= need.toInt()
    if (!geometryOk) return false
    return try {
        // Respect JavaCV's limit (height * stride); never clear() to capacity.
        val src = buf.duplicate().order(buf.order())
        src.position(0)
        val bgrRow =
            if (rowScratch != null && rowScratch.size >= rowBgr) rowScratch else ByteArray(rowBgr)
        for (y in 0 until height) {
            val lineStart = y * stride
            src.limit(lineStart + rowBgr)
            src.position(lineStart)
            src.get(bgrRow)
            var si = 0
            var di = y * rowBgra
            while (si < rowBgr) {
                dest[di++] = bgrRow[si++]
                dest[di++] = bgrRow[si++]
                dest[di++] = bgrRow[si++]
                dest[di++] = 0xFF.toByte()
            }
        }
        true
    } catch (e: BufferUnderflowException) {
        System.err.println("copyFrameToBgra skipped: $e")
        false
    }
}
