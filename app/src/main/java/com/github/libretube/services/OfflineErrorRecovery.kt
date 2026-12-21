package com.github.libretube.services

/**
 * Decides whether a failed offline video is prepared again where it stopped: once, until it plays
 * again, so a file that can't be played still ends in the error.
 */
internal class OfflineErrorRecovery {
    private var retriedVideoId: String? = null

    /** @return whether [videoId] is prepared again rather than stopped */
    fun shouldRetry(videoId: String, fileExists: Boolean): Boolean {
        if (!fileExists || retriedVideoId == videoId) return false
        retriedVideoId = videoId
        return true
    }

    fun onPlaying() {
        retriedVideoId = null
    }
}
