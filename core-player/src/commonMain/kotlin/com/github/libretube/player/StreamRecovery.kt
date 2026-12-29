package com.github.libretube.player

import com.github.libretube.player.parser.SabrStreamException
import java.io.IOException

enum class RecoveryStep {
    /** Go on in the same file through a new link. */
    RENEW,

    /** Open the video again at the same time, in whatever format there is now. */
    REOPEN,

    /** Stop, and leave it to the user to try again. */
    RETRY,
}

/**
 * Decides what is done about a stream that was lost: one renewal of the link if that can help, then
 * one reopening, then it is up to the user. A stream that is lost again soon after it recovered
 * isn't worth another attempt.
 *
 * Safe to use from several threads, as the audio and video of a video may be lost on their own.
 */
class StreamRecovery(
    private val nowMillis: () -> Long = { System.nanoTime() / NanosPerMilli },
) {
    /** What is or was last done about the current loss, or null if nothing is lost. */
    private var step: RecoveryStep? = null
    private var recoveredAt: Long? = null

    /**
     * Whether a renewed link was no use either. YouTube limits some direct links to the first
     * minute, so the video is better opened another way until the next one starts.
     */
    @get:Synchronized
    var avoidsDirectLinks = false
        private set

    val isRecovering: Boolean
        @Synchronized get() = step == RecoveryStep.RENEW || step == RecoveryStep.REOPEN

    val hasGivenUp: Boolean
        @Synchronized get() = step == RecoveryStep.RETRY

    /** Another video starts, or the user tries again. */
    @Synchronized
    fun reset() {
        step = null
        recoveredAt = null
        avoidsDirectLinks = false
    }

    /** The user tries again, and that opens the video anew. */
    @Synchronized
    fun onReopenedByUser() {
        step = RecoveryStep.REOPEN
        recoveredAt = null
    }

    /** The player reports a lost stream, and that a new link can't be used for it. */
    @Synchronized fun onLost(): RecoveryStep = next(canRenew = false).also(::take)

    /**
     * The player or an attempt to recover failed with [error]. Anything but a lost stream is left
     * to the user.
     */
    @Synchronized
    fun onError(error: Throwable?): RecoveryStep {
        val canRenew = error.isExpiredLink()
        return (if (isLoss(error)) next(canRenew) else RecoveryStep.RETRY).also(::take)
    }

    /** Whether the link may be renewed. If not, nothing changes: the stream is yet to be lost. */
    @Synchronized
    fun beginRenewal(): Boolean {
        val isAllowed = next(canRenew = true) == RecoveryStep.RENEW
        if (isAllowed) step = RecoveryStep.RENEW
        return isAllowed
    }

    /** The stream can be read again. */
    @Synchronized
    fun onRecovered() {
        if (!isRecovering) return
        step = null
        recoveredAt = nowMillis()
    }

    /**
     * Whether a player without anything to play is done. It isn't while it starts, recovers or is
     * about to.
     */
    @Synchronized
    fun isDoneWhenIdle(
        error: Throwable?,
        isTransitioning: Boolean,
        hasPlaybackStarted: Boolean,
        hasConnectedControllers: Boolean,
    ): Boolean {
        val isUnused = hasPlaybackStarted && !hasConnectedControllers && !isTransitioning
        val recovers = isLoss(error) && next(error.isExpiredLink()) != RecoveryStep.RETRY
        return isUnused && !isRecovering && !recovers
    }

    private fun take(next: RecoveryStep) {
        if (step == RecoveryStep.RENEW && next == RecoveryStep.REOPEN) avoidsDirectLinks = true
        step = next
    }

    private fun next(canRenew: Boolean): RecoveryStep =
        when (step) {
            null ->
                when {
                    hasJustRecovered() -> RecoveryStep.RETRY
                    canRenew -> RecoveryStep.RENEW
                    else -> RecoveryStep.REOPEN
                }
            RecoveryStep.RENEW -> RecoveryStep.REOPEN
            RecoveryStep.REOPEN,
            RecoveryStep.RETRY -> RecoveryStep.RETRY
        }

    private fun hasJustRecovered() = recoveredAt?.let { nowMillis() - it < StableMillis } == true

    companion object {
        private const val StableMillis = 30_000L
        private const val NanosPerMilli = 1_000_000L
        private const val MaxCauseDepth = 16

        /** 403, 404, 410 and 416 are what YouTube answers to a link that is no longer valid. */
        @Suppress("MagicNumber") val ExpiredLinkCodes = setOf(403, 404, 410, 416)

        /** Whether the connection to a stream was lost, rather than that it can't be played. */
        fun isLoss(error: Throwable?): Boolean =
            error.causes().any {
                it is IOException || it is HttpFailure || it is SabrStreamException
            }

        private fun Throwable?.isExpiredLink(): Boolean =
            causes().any {
                when (it) {
                    is HttpFailure -> it.code in ExpiredLinkCodes
                    is SabrStreamException ->
                        it.isReloadRequired || it.httpStatusCode in ExpiredLinkCodes
                    else -> false
                }
            }

        /** Limited, as a cause may lead back to itself. */
        private fun Throwable?.causes(): Sequence<Throwable> =
            generateSequence(this) { it.cause }.take(MaxCauseDepth)
    }
}
