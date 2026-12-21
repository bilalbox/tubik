package com.github.libretube.player

import java.lang.management.ManagementFactory
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SyncTraceTest {
    private var now = 0L
    private val clock = NanoClock { now }

    @Test
    fun `periodic samples are limited to the interval while transitions always record`() {
        val trace = SyncTrace(capacity = 16, intervalNs = 1_000, clockNs = clock)
        assertTrue(trace.isSampleDue())
        trace.record(SyncTrace.Event.SAMPLE)
        now = 999
        assertFalse(trace.isSampleDue())
        trace.record(SyncTrace.Event.FLUSH)
        now = 1_000
        assertTrue(trace.isSampleDue())
        assertEquals(2, trace.size)
        assertEquals(SyncTrace.Event.FLUSH, trace.eventAt(1))
        assertEquals(999L, trace.elapsedNsAt(1))
    }

    @Test
    fun `history is bounded and keeps the newest snapshots in order`() {
        val trace = SyncTrace(capacity = 4, intervalNs = 1, clockNs = clock)
        for (i in 0 until 10) {
            now = i.toLong()
            trace[SyncTrace.Field.SOURCE_FRAMES] = i * 100L
            trace.record(SyncTrace.Event.SAMPLE)
        }
        assertEquals(4, trace.size)
        assertEquals(10L, trace.totalRecorded)
        assertEquals(
            listOf(600L, 700L, 800L, 900L),
            (0 until 4).map { trace.valueAt(it, SyncTrace.Field.SOURCE_FRAMES) },
        )
    }

    @Test
    fun `unset fields are unknown, not zero, and do not leak into the next snapshot`() {
        val trace = SyncTrace(capacity = 4, clockNs = clock)
        trace[SyncTrace.Field.GENERATION] = 3
        trace[SyncTrace.Field.SILENCE_FRAMES] = 0
        trace.record(SyncTrace.Event.STALL_MUTE)
        trace.record(SyncTrace.Event.SAMPLE)
        assertEquals(0L, trace.valueAt(0, SyncTrace.Field.SILENCE_FRAMES))
        assertEquals(SyncTrace.UNKNOWN, trace.valueAt(0, SyncTrace.Field.PLAYED_FRAMES))
        assertEquals(SyncTrace.UNKNOWN, trace.valueAt(1, SyncTrace.Field.GENERATION))
        val dump = trace.dump().lines()
        assertTrue(dump[0].startsWith("t_ms event generation"))
        assertTrue(dump[1].startsWith("0 stall_mute 3 ?"))
    }

    @Test
    fun `publish hands the dump to the sink`() {
        var published = ""
        val trace = SyncTrace(capacity = 2, clockNs = clock, sink = { published = it })
        trace.record(SyncTrace.Event.END_OF_STREAM)
        trace.publish()
        assertTrue(published.contains("end_of_stream"))
    }

    @Test
    fun `recording allocates nothing`() {
        val bean = ManagementFactory.getThreadMXBean() as com.sun.management.ThreadMXBean
        val trace = SyncTrace(capacity = 600, intervalNs = 0)
        val histogram = RealTimeFactorHistogram()
        fun burst() {
            for (i in 0 until 1_000_000) {
                if (trace.isSampleDue()) {
                    trace[SyncTrace.Field.SOURCE_FRAMES] = i.toLong()
                    trace[SyncTrace.Field.FLAGS] = SyncTrace.FLAG_ENABLED
                    trace.record(SyncTrace.Event.SAMPLE)
                }
                histogram.record(processingNs = i % 5_000L, audioNs = 32_000_000L)
            }
        }
        burst() // warm up: JIT compilation allocates
        val thread = Thread.currentThread().threadId()
        val before = bean.getThreadAllocatedBytes(thread)
        burst()
        val allocated = bean.getThreadAllocatedBytes(thread) - before
        assertTrue("recording allocated $allocated bytes", allocated < 4_096)
    }

    @Test
    fun `real-time factor quantiles come from fixed buckets`() {
        val histogram = RealTimeFactorHistogram()
        assertEquals(SyncTrace.UNKNOWN, histogram.quantilePermille(0.5))
        // 90 calls at 10 % of real time, 9 at 60 %, 1 slower than real time.
        repeat(90) { histogram.record(processingNs = 3_200_000, audioNs = 32_000_000) }
        repeat(9) { histogram.record(processingNs = 19_200_000, audioNs = 32_000_000) }
        histogram.record(processingNs = 48_000_000, audioNs = 32_000_000)
        assertEquals(128L, histogram.quantilePermille(0.5)) // 100 permille is below 128
        assertEquals(1_024L, histogram.quantilePermille(0.95)) // 600 permille
        assertEquals(1_024L, histogram.quantilePermille(0.99))
        assertEquals(2_048L, histogram.quantilePermille(1.0)) // 1500 permille
        histogram.record(processingNs = 1, audioNs = 0) // ignored
        histogram.record(processingNs = 100_000_000, audioNs = 32_000_000)
        assertEquals(Long.MAX_VALUE, histogram.quantilePermille(1.0))
        histogram.clear()
        assertEquals(SyncTrace.UNKNOWN, histogram.quantilePermille(0.5))
    }

    @Test
    fun `media duration is taken at the effective speed`() {
        val histogram = RealTimeFactorHistogram()
        // One second of 16 kHz audio at 2x lasts 0.5 s; 0.25 s of processing is 500 permille.
        histogram.recordMedia(250_000_000L, frames = 16_000, sampleRate = 16_000, speed = 2f)
        histogram.recordMedia(1L, frames = 16_000, sampleRate = 16_000, speed = 0f) // ignored
        histogram.recordMedia(1L, frames = 16_000, sampleRate = 0, speed = 1f) // ignored
        assertEquals(512L, histogram.quantilePermille(1.0))
        val trace = SyncTrace(capacity = 1, clockNs = clock)
        trace.setSpeed(1.5f)
        trace.setRealTimeFactor(histogram)
        trace.record(SyncTrace.Event.SAMPLE)
        assertEquals(1_500L, trace.valueAt(0, SyncTrace.Field.SPEED_PERMILLE))
        assertEquals(512L, trace.valueAt(0, SyncTrace.Field.RTF_P99_PERMILLE))
    }
}
