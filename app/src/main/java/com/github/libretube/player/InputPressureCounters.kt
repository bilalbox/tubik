package com.github.libretube.player

/**
 * Back-pressure on the Music Removal input ring, written by the playback thread only.
 *
 * A rejected attempt is a retry of media the caller still holds, so none of these counts lost
 * audio. A pressure episode starts at the first rejection after input was accepted.
 */
class InputPressureCounters {
    @Volatile
    var acceptedFrames: Long = 0L
        private set

    @Volatile
    var rejectedAttempts: Long = 0L
        private set

    @Volatile
    var pressureEpisodes: Long = 0L
        private set

    @Volatile
    var queuedSlotsHighWater: Int = 0
        private set

    private var inEpisode = false

    internal fun record(acceptedFrames: Long, ringFull: Boolean, queuedSlots: Int) {
        this.acceptedFrames += acceptedFrames
        if (queuedSlots > queuedSlotsHighWater) queuedSlotsHighWater = queuedSlots
        if (ringFull && acceptedFrames == 0L) {
            rejectedAttempts++
            if (!inEpisode) {
                inEpisode = true
                pressureEpisodes++
            }
        } else if (acceptedFrames > 0L) {
            inEpisode = false
        }
    }
}
