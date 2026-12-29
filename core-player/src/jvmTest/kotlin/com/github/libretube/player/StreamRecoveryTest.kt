package com.github.libretube.player

import com.github.libretube.player.RecoveryStep.RENEW
import com.github.libretube.player.RecoveryStep.REOPEN
import com.github.libretube.player.RecoveryStep.RETRY
import com.github.libretube.player.parser.SabrStreamException
import java.io.IOException
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class StreamRecoveryTest {
    private var now = 0L
    private val recovery = StreamRecovery { now }
    private val expired = HttpFailure(403)
    private val offline = IOException("offline")

    @Test
    fun `each loss gets one renewal, one reopening, and then it is up to the user`() {
        assertEquals(RENEW, recovery.onError(expired))
        assertTrue(recovery.isRecovering)
        assertEquals(REOPEN, recovery.onError(expired))
        assertEquals(RETRY, recovery.onError(expired))
        assertEquals(RETRY, recovery.onLost())
        assertTrue(recovery.hasGivenUp && !recovery.isRecovering)
        recovery.onRecovered()
        assertTrue(recovery.hasGivenUp)
        recovery.reset()
        assertEquals(RENEW, recovery.onError(expired))
    }

    @Test
    fun `a new link is only tried if the old one expired`() {
        for (code in listOf(403, 404, 410, 416)) {
            recovery.reset()
            assertEquals(RENEW, recovery.onError(IOException(HttpFailure(code))))
        }
        for (reload in listOf(true, false)) {
            recovery.reset()
            val error = SabrStreamException("SABR", isReloadRequired = reload)
            assertEquals(if (reload) RENEW else REOPEN, recovery.onError(error))
        }
        for (error in listOf(offline, HttpFailure(500), RuntimeException(offline))) {
            recovery.reset()
            assertEquals(REOPEN, recovery.onError(error))
            assertEquals(RETRY, recovery.onError(error))
        }
    }

    @Test
    fun `an error that isn't a loss is left to the user at once`() {
        assertEquals(RETRY, recovery.onError(IllegalStateException("decoder")))
        recovery.reset()
        assertEquals(RETRY, recovery.onError(null))
        val circular = RuntimeException("a")
        circular.initCause(RuntimeException("b", circular))
        recovery.reset()
        assertEquals(RETRY, recovery.onError(circular))
    }

    @Test
    fun `a loss within 30 seconds of recovering is left to the user, a later one isn't`() {
        recovery.onError(expired)
        now = 5_000
        recovery.onRecovered()
        now = 34_999
        assertFalse(recovery.beginRenewal())
        assertEquals(RETRY, recovery.onLost())

        recovery.reset()
        recovery.onError(expired)
        recovery.onRecovered()
        now += 30_000
        // as often as it takes, such as for a long video whose links expire twice
        repeat(3) {
            assertEquals(RENEW, recovery.onError(expired))
            recovery.onRecovered()
            now += 30_000
        }
    }

    @Test
    fun `a refused renewal leaves the reopening for when the stream is lost`() {
        assertTrue(recovery.beginRenewal())
        assertFalse(recovery.beginRenewal())
        assertEquals(REOPEN, recovery.onLost())
        assertFalse(recovery.beginRenewal())
        assertEquals(RETRY, recovery.onLost())
    }

    @Test
    fun `direct links are avoided once a renewed one is refused, until the next video`() {
        recovery.onError(expired)
        assertFalse(recovery.avoidsDirectLinks)
        recovery.onError(expired)
        assertTrue(recovery.avoidsDirectLinks)
        recovery.onRecovered()
        now += 60_000
        recovery.onLost()
        recovery.onLost()
        recovery.onReopenedByUser()
        assertTrue(recovery.avoidsDirectLinks)
        recovery.reset()
        assertFalse(recovery.avoidsDirectLinks)

        // Desktop renews before the stream counts as lost
        recovery.beginRenewal()
        recovery.onLost()
        assertTrue(recovery.avoidsDirectLinks)
    }

    @Test
    fun `direct links stay after a lost connection`() {
        recovery.onError(offline)
        recovery.onError(offline)
        assertFalse(recovery.avoidsDirectLinks)
        recovery.reset()
        recovery.onError(expired)
        recovery.onRecovered()
        now += 60_000
        recovery.onError(offline)
        assertFalse(recovery.avoidsDirectLinks)
    }

    @Test
    fun `the user can try again right after a loss, and gets one attempt for it`() {
        recovery.onLost()
        recovery.onLost()
        recovery.onReopenedByUser()
        assertTrue(recovery.isRecovering)
        assertEquals(RETRY, recovery.onError(offline))
    }

    @Test
    fun `an idle player is done unless it starts, recovers or is watched`() {
        fun isDone(
            error: Throwable? = null,
            starts: Boolean = false,
            hasStarted: Boolean = true,
            isWatched: Boolean = false,
        ) = recovery.isDoneWhenIdle(error, starts, hasStarted, isWatched)

        assertTrue(isDone())
        assertFalse(isDone(starts = true))
        assertFalse(isDone(hasStarted = false))
        assertFalse(isDone(isWatched = true))
        assertFalse(isDone(error = expired))
        assertTrue(isDone(error = IllegalStateException("decoder")))
        recovery.onError(expired)
        assertFalse(isDone())
        recovery.onError(expired)
        recovery.onError(expired)
        assertTrue(isDone(error = expired))
    }
}
