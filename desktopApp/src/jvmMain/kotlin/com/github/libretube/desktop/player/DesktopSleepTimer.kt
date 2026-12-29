package com.github.libretube.desktop.player

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.setValue
import com.github.libretube.domain.PlaybackQueue
import com.github.libretube.shared.ui.player.SleepTimerControl
import kotlin.concurrent.thread

/**
 * Simple wall-clock sleep timer that pauses [player] when it reaches zero, and keeps the next video
 * from starting.
 */
class DesktopSleepTimer(private val player: DesktopPlayer) : SleepTimerControl {
    private var deadlineMs: Long = 0L

    override var timeLeftMillis by mutableLongStateOf(0L)
        private set

    private var worker: Thread? = null

    override fun start(minutes: Long) {
        stop()
        val duration = minutes.coerceAtLeast(0L) * MS_PER_MINUTE
        if (duration <= 0L) return
        deadlineMs = System.currentTimeMillis() + duration
        timeLeftMillis = duration
        worker =
            thread(isDaemon = true, name = "tubik-sleep-timer") {
                while (!Thread.currentThread().isInterrupted) {
                    val left = (deadlineMs - System.currentTimeMillis()).coerceAtLeast(0L)
                    timeLeftMillis = left
                    if (left == 0L) {
                        player.pause()
                        PlaybackQueue.instance.cancelCountdown()
                        return@thread
                    }
                    Thread.sleep(TICK_MS)
                }
            }
    }

    override fun stop() {
        worker?.interrupt()
        worker = null
        deadlineMs = 0L
        timeLeftMillis = 0L
    }

    private companion object {
        const val MS_PER_MINUTE = 60_000L
        const val TICK_MS = 500L
    }
}
