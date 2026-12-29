package com.github.libretube.services

import com.github.libretube.api.obj.StreamItem
import com.github.libretube.domain.AfterVideo
import com.github.libretube.domain.PlaybackQueue

/**
 * The queue as one player service plays it.
 *
 * @param isAudioOnly whether there is no picture, however visible the app is
 */
internal class ServiceQueue(
    private val queue: PlaybackQueue,
    private val isAudioOnly: () -> Boolean,
    private val play: (videoId: String) -> Unit,
    private val replay: () -> Unit,
) {
    /** It isn't cleared if the user has started another one. */
    private var id = queue.contents.value.id
    private var isVideoVisible = false
    private val isPictureSeen
        get() = isVideoVisible && !isAudioOnly()

    fun onStarted() {
        id = queue.contents.value.id
    }

    /** [item] was loaded and is about to be played. */
    fun setCurrent(item: StreamItem) {
        queue.updateCurrent(item)
        onStarted()
    }

    /** @param related the videos related to the one that has ended */
    fun onVideoEnded(related: List<StreamItem>) {
        when (val next = queue.afterVideo(related, isPictureSeen)) {
            AfterVideo.Replay -> replay()
            is AfterVideo.Play -> play(next.videoId)
            AfterVideo.CountDown,
            AfterVideo.Stop -> Unit
        }
    }

    fun endCountdown() {
        queue.endCountdown()?.let(play)
    }

    /** @param isVisible whether the player UI can show the picture, and so a countdown */
    fun setVisible(isVisible: Boolean) {
        isVideoVisible = isVisible
        onPictureChanged()
    }

    /** The next video doesn't wait for a countdown that nobody sees anymore. */
    fun onPictureChanged() {
        if (!isPictureSeen) endCountdown()
    }

    fun clear() = queue.clear(id)
}
