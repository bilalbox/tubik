package com.github.libretube.desktop.player

import com.github.libretube.constants.PreferenceKeys
import com.github.libretube.shared.ui.app.PlayRequest
import java.io.IOException
import kotlinx.coroutines.cancel
import org.junit.Assert.assertEquals
import org.junit.Test

/** Watch positions and seeking across [DesktopPlaybackCoordinator]. */
class DesktopPlaybackHistoryTest : DesktopPlaybackFixture() {
    @Test
    fun `a video that ended counts as fully watched`() {
        coordinator.play(PlayRequest("one"))
        awaitPlays(1)
        val item = engine.currentItem!!

        // The last frames can end a little before the stated length.
        engine.positionMs = item.durationMs / 2
        coordinator.onItemEnded(item)

        waitUntil { positions["one"] == item.durationMs }
        assertEquals(item.durationMs, positions["one"])
    }

    @Test
    fun `a video continues at its saved position unless it was watched or a time is given`() {
        positions["half"] = 300_000L
        positions["done"] = 595_000L
        coordinator.play(PlayRequest("half"))
        awaitPlays(1)
        coordinator.play(PlayRequest("done"))
        awaitPlays(2)
        coordinator.play(PlayRequest("half", timestampSeconds = 7L))
        awaitPlays(3)

        assertEquals(listOf("half" to 300_000L, "done" to 0L, "half" to 7_000L), engine.played)
    }

    @Test
    fun `reopening a video keeps its saved position in the history`() {
        positions["half"] = 300_000L
        coordinator.play(PlayRequest("half"))
        awaitPlays(1)
        waitUntil { "half" in history }
        assertEquals(300_000L, positions["half"])
    }

    @Test
    fun `positions are neither used nor written when remembering them is off`() {
        settings.putString(PreferenceKeys.WATCH_POSITIONS, "never")
        positions["half"] = 300_000L
        coordinator.play(PlayRequest("half"))
        awaitPlays(1)
        waitUntil { "half" in history }
        engine.positionMs = 60_000L
        coordinator.saveWatchPosition()

        assertEquals("half" to 0L, engine.played.single())
        assertEquals(300_000L, positions["half"])
    }

    @Test
    fun `closing the window saves the position even though its scope is gone`() {
        coordinator.play(PlayRequest("half"))
        awaitPlays(1)
        awaitSettled("half")
        engine.positionMs = 120_000L

        scope.cancel()
        coordinator.dispose()

        assertEquals(120_000L, positions["half"])
    }

    @Test
    fun `a failed seek is reported instead of thrown`() {
        coordinator.play(PlayRequest("one"))
        awaitPlays(1)
        awaitSettled("one")
        engine.seekFailure = IOException("network down")

        // Seeks are dropped until the start has fully finished.
        waitUntil {
            coordinator.seekAsync(5_000L)
            failures.isNotEmpty()
        }

        assertEquals("network down", failures.first().message)
        failures.clear()
        // Playback commands still work.
        engine.seekFailure = null
        coordinator.play(PlayRequest("half"))
        awaitPlays(2)
    }
}
