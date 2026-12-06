package com.github.libretube.desktop.player

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import java.io.IOException
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Tells a lost stream connection from the end of the media. JavaCV reports a failed read as the end
 * of the stream; [RangedHttpInputStream.failure] says whether it was one.
 */
internal class StreamLoss(private val onLost: (IOException) -> Unit) {
    private val reported = AtomicBoolean(false)

    /** Whether the current item lost a stream; set until [reset]. */
    var failed by mutableStateOf(false)
        private set

    fun reset() {
        reported.set(false)
        failed = false
    }

    /** True when [stream] lost its connection for good; only the first such call reports it. */
    fun check(label: String, stream: RangedHttpInputStream?): Boolean {
        val lost = stream?.failure ?: return false
        if (reported.compareAndSet(false, true)) {
            System.err.println("$label stream lost: $lost")
            failed = true
            onLost(lost)
        }
        return true
    }
}
