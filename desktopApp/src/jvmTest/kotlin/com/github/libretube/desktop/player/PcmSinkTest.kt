package com.github.libretube.desktop.player

import org.junit.Assert.assertTrue
import org.junit.Test

class PcmSinkTest {
    @Test
    fun `createDesktopPcmSink opens and accepts a short write`() {
        createDesktopPcmSink().use { sink ->
            val frames = 480 // 10 ms at 48 kHz
            sink.write(FloatArray(frames * sink.channels), frames)
            // Device path or clock-only both must accept writes without throwing.
            assertTrue(sink.playedFrames() >= 0)
        }
    }
}

private fun PcmSink.use(block: (PcmSink) -> Unit) {
    try {
        block(this)
    } finally {
        close()
    }
}
