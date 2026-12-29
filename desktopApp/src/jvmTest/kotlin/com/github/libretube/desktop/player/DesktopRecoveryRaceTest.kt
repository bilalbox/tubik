package com.github.libretube.desktop.player

import com.github.libretube.shared.ui.app.PlayRequest
import java.io.IOException
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import kotlinx.coroutines.asCoroutineDispatcher
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** As in the window, results wait for their turn on one thread, and may be outdated by then. */
class DesktopRecoveryRaceTest :
    DesktopPlaybackFixture(
        Executors.newSingleThreadExecutor { Thread(it, "window").apply { isDaemon = true } }
            .asCoroutineDispatcher(),
    ) {
    @Test
    fun `a refused video is not opened again after the player was closed`() {
        val isOpening = CountDownLatch(1)
        val refusal = CountDownLatch(1)
        engine.beforePlay = {
            isOpening.countDown()
            refusal.await()
        }
        engine.playFailure = IOException("HTTP 403")
        coordinator.play(PlayRequest("one"))
        isOpening.await()
        coordinator.stopAndSave()
        refusal.countDown()
        waitUntil { engine.stopped }
        Thread.sleep(SETTLE_MS)
        assertEquals(Int.MAX_VALUE - 1, engine.playFailuresLeft)
        assertEquals(listOf("opening"), notices)
        assertTrue(failures.isEmpty())
    }
}
