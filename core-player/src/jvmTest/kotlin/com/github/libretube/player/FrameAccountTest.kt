package com.github.libretube.player

import java.util.Random
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class FrameAccountTest {
    private val rates =
        listOf(44_100 to 16_000, 48_000 to 16_000, 16_000 to 16_000, 8_000 to 16_000)

    @Test
    fun `chunk boundaries never change the converted total`() {
        val random = Random(48)
        for ((inRate, outRate) in rates) {
            repeat(20) {
                val account = FrameAccount(inRate, outRate)
                var added = 0L
                var total = 0L
                repeat(500) {
                    val chunk = random.nextInt(4_097).toLong()
                    total += chunk
                    added += account.addSource(chunk)
                }
                val exact = total * outRate / inRate
                assertEquals("$inRate->$outRate", exact, added)
                assertEquals(exact, account.expectedOutputFrames)
            }
        }
    }

    @Test
    fun `converting each buffer independently would drift where the account does not`() {
        // 1024-frame AAC buffers at 44.1 kHz: 371.52 output frames each at 16 kHz.
        val account = FrameAccount(44_100, 16_000)
        var perBufferRounded = 0L
        var cumulative = 0L
        repeat(10_000) {
            perBufferRounded += 1024L * 16_000 / 44_100
            cumulative += account.addSource(1024)
        }
        assertEquals(10_240_000L * 16_000 / 44_100, cumulative)
        assertTrue("per-buffer rounding loses frames", cumulative - perBufferRounded >= 5_000)
    }

    @Test
    fun `uneven final chunks and short clips round down at most one frame`() {
        for ((inRate, outRate) in rates) {
            for (frames in listOf(0L, 1L, 2L, 3L, 511L, 513L, 1_023L, 44_101L)) {
                val account = FrameAccount(inRate, outRate)
                account.addSource(frames)
                val exactTimesIn = frames * outRate
                val error = exactTimesIn - account.expectedOutputFrames * inRate
                assertTrue("$frames at $inRate->$outRate", error in 0 until inRate)
            }
        }
    }

    @Test
    fun `owed output is accepted media not yet represented`() {
        val account = FrameAccount(48_000, 16_000)
        account.addSource(4_800)
        assertEquals(1_600L, account.owedOutputFrames)
        account.addOutput(1_024)
        assertEquals(576L, account.owedOutputFrames)
        account.addOutput(1_000)
        assertEquals("over-delivery is not negative debt", 0L, account.owedOutputFrames)
        account.reset()
        assertEquals(0L, account.sourceFrames)
        assertEquals(0L, account.owedOutputFrames)
    }

    @Test
    fun `identity rates pass frames through and long streams do not overflow`() {
        assertEquals(123_456L, FrameAccount.convertFrames(123_456L, 16_000, 16_000))
        // Ten hours at 48 kHz.
        val tenHours = 48_000L * 3_600 * 10
        assertEquals(16_000L * 3_600 * 10, FrameAccount.convertFrames(tenHours, 48_000, 16_000))
    }
}
