package com.github.libretube.player

import androidx.media3.common.C
import androidx.media3.common.audio.AudioProcessor
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** Plan 048 step 5: the processor's debug trace records transitions and accounting it can see. */
@androidx.media3.common.util.UnstableApi
@Suppress("DEPRECATION") // Media3 AudioProcessor.flush() tested directly
class MusicRemovalSyncTraceTest {
    private val blockFrames = 5_000
    private val ids = 0..7

    @Test
    fun `a failure, end of stream and release leave matching snapshots`() {
        var published = ""
        val trace = SyncTrace(intervalNs = 0L, sink = { published = it })
        val processor =
            MusicRemovalAudioProcessor(
                engine = HopBufferingFakeEngine(failingProcessCalls = setOf(3)),
                isMusicRemovalEnabled = { true },
                outputWaitTimeoutMs = 0L,
                syncTrace = trace,
            )
        processor.configure(AudioProcessor.AudioFormat(16_000, 1, C.ENCODING_PCM_16BIT))
        processor.flush()
        val out = ArrayList<Short>()
        ProcessorPcm.pumpToEnd(processor, ids.map { ProcessorPcm.blocks(it..it, blockFrames) }, out)

        val events = (0 until trace.size).map(trace::eventAt)
        assertEquals(SyncTrace.Event.FLUSH, events.first())
        assertTrue(events.toString(), SyncTrace.Event.SAMPLE in events)
        assertTrue(events.toString(), SyncTrace.Event.END_OF_STREAM in events)

        // Sampling is only on the playback thread, so a failure is seen on a later queueInput.
        val total = ids.count() * blockFrames.toLong()
        val eos = events.lastIndexOf(SyncTrace.Event.END_OF_STREAM)
        assertEquals(total, trace.valueAt(eos, SyncTrace.Field.SOURCE_FRAMES))
        assertEquals(16_000L, trace.valueAt(eos, SyncTrace.Field.INPUT_RATE))
        assertEquals(1_000L, trace.valueAt(eos, SyncTrace.Field.SPEED_PERMILLE))
        assertEquals(0L, trace.valueAt(eos, SyncTrace.Field.LATENCY_FRAMES))
        val flags = trace.valueAt(eos, SyncTrace.Field.FLAGS)
        assertEquals(SyncTrace.FLAG_ENABLED, flags and SyncTrace.FLAG_ENABLED)

        processor.reset()
        assertTrue(published.lines().first().startsWith("t_ms event"))
        assertTrue(published.contains("end_of_stream"))
        // reset() flushes after the worker finished: the failed call (5 000 frames) and the
        // 152-frame partial hop its reset dropped were answered with 5 152 frames of silence.
        val last = trace.size - 1
        assertEquals(SyncTrace.Event.FLUSH, trace.eventAt(last))
        assertEquals(1L, trace.valueAt(last, SyncTrace.Field.FAILURES))
        assertEquals(5_152L, trace.valueAt(last, SyncTrace.Field.SILENCE_FRAMES))
        assertNotEquals(SyncTrace.UNKNOWN, trace.valueAt(last, SyncTrace.Field.RTF_P50_PERMILLE))
        assertEquals(total.toInt(), out.size)
    }

    @Test
    fun `without a trace nothing is recorded or published`() {
        val processor =
            MusicRemovalAudioProcessor(
                engine = HopBufferingFakeEngine(),
                isMusicRemovalEnabled = { true },
                outputWaitTimeoutMs = 0L,
            )
        processor.configure(AudioProcessor.AudioFormat(16_000, 1, C.ENCODING_PCM_16BIT))
        processor.flush()
        val out = ArrayList<Short>()
        ProcessorPcm.pumpToEnd(processor, listOf(ProcessorPcm.blocks(0..1, blockFrames)), out)
        processor.reset()
        assertEquals(2 * blockFrames, out.size)
    }
}
