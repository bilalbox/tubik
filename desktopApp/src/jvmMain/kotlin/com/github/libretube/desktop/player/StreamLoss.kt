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
    fun check(label: String, stream: ManagedMediaStream?): Boolean {
        val lost = stream?.failure ?: return false
        report(label, lost)
        return true
    }

    /** Marks the item as lost because of [cause], unless that was already reported. */
    fun report(label: String, cause: IOException) {
        if (!reported.compareAndSet(false, true)) return
        System.err.println("$label stream lost: $cause")
        failed = true
        onLost(cause)
    }
}
