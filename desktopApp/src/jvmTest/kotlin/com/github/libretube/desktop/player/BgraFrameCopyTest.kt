package com.github.libretube.desktop.player

import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import org.bytedeco.javacv.Frame

class BgraFrameCopyTest {
    @Test
    fun copiesBgr24ToBgraRespectingStrideAndLimit() {
        val width = 2
        val height = 2
        val stride = 8 // padded past width*3=6
        val frame =
            Frame().apply {
                imageWidth = width
                imageHeight = height
                imageStride = stride
            }
        // capacity larger than limit — clear() would expose the 0xEE pad and SEGV on a short
        // native mapping; we must only read within limit.
        val native = ByteBuffer.allocateDirect(stride * height + 64).order(ByteOrder.nativeOrder())
        native.clear()
        // row0: B0 G0 R0 | B1 G1 R1 | pad pad
        native.put(0, 10)
        native.put(1, 20)
        native.put(2, 30)
        native.put(3, 40)
        native.put(4, 50)
        native.put(5, 60)
        native.put(6, 0xEE.toByte())
        native.put(7, 0xEE.toByte())
        // row1
        native.put(8, 70)
        native.put(9, 80)
        native.put(10, 90)
        native.put(11, 100)
        native.put(12, 110)
        native.put(13, 120)
        native.position(0)
        native.limit(stride * height)

        val dest = ByteArray(width * height * VideoDecoder.BYTES_PER_PIXEL)
        assertTrue(copyFrameToBgra(frame, native, dest, width, height))

        // pixel (0,0) BGRA
        assertEquals(10.toByte(), dest[0])
        assertEquals(20.toByte(), dest[1])
        assertEquals(30.toByte(), dest[2])
        assertEquals(0xFF.toByte(), dest[3])
        // pixel (1,0)
        assertEquals(40.toByte(), dest[4])
        assertEquals(50.toByte(), dest[5])
        assertEquals(60.toByte(), dest[6])
        assertEquals(0xFF.toByte(), dest[7])
        // pixel (0,1)
        assertEquals(70.toByte(), dest[8])
        assertEquals(80.toByte(), dest[9])
        assertEquals(90.toByte(), dest[10])
        assertEquals(0xFF.toByte(), dest[11])
    }

    @Test
    fun rejectsMismatchedFrameSize() {
        val frame =
            Frame().apply {
                imageWidth = 4
                imageHeight = 2
                imageStride = 12
            }
        val buf = ByteBuffer.allocate(12 * 2)
        buf.limit(12 * 2)
        val dest = ByteArray(2 * 2 * 4)
        assertFalse(copyFrameToBgra(frame, buf, dest, width = 2, height = 2))
    }
}
