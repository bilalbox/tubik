package com.github.libretube.shared.ui.player

import com.github.libretube.api.obj.StreamItem
import com.github.libretube.constants.WatchedRule
import com.github.libretube.repo.WatchStateStore
import com.github.libretube.util.PlayingQueue
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch

/** Whether the videos of the queue were watched. Only those [shown] are ever changed. */
internal class QueueWatchState(
    private val scope: CoroutineScope,
    private val watchState: WatchStateStore,
    private val shown: () -> List<StreamItem>,
    private val onError: (Exception) -> Unit,
) {
    fun markWatched() = forEach { watchState.markWatched(it) }

    fun markUnwatched() = forEach {
        watchState.removeFromHistory(it.videoId)
        watchState.restorePosition(it.videoId, null)
    }

    /** Keeps the current video. */
    fun removeWatched() {
        val items = shown()
        scope.launch {
            attempt(onError) {
                val current = PlayingQueue.getCurrent()?.videoId
                val watched =
                    items
                        .map { it.videoId to it }
                        .filter { (id, item) -> id != current && isWatched(id, item.duration) }
                        .mapTo(mutableSetOf()) { it.first }
                PlayingQueue.setStreams(
                    PlayingQueue.getStreams().filter { it.videoId !in watched },
                )
            }
        }
    }

    private suspend fun isWatched(videoId: String, duration: Long?): Boolean {
        val position = watchState.position(videoId)
        return position != null && WatchedRule.isVideoWatched(position, duration)
    }

    private fun forEach(action: suspend (StreamItem) -> Unit) {
        val items = shown()
        scope.launch { items.forEach { item -> attempt(onError) { action(item) } } }
    }
}

/** [currentIndex] is that of the video being played. */
internal fun List<StreamItem>.sorted(order: QueueOrder, currentIndex: Int): List<StreamItem> =
    when (order) {
        QueueOrder.CREATION_DATE -> sortedBy { it.uploaded }
        QueueOrder.MOST_VIEWS -> sortedByDescending { it.views }
        QueueOrder.UPLOADER_NAME -> sortedBy { it.uploaderName }
        // what was already played stays before the current video
        QueueOrder.SHUFFLE -> take(currentIndex + 1) + drop(currentIndex + 1).shuffled()
        QueueOrder.REVERSE -> reversed()
    }

// anything can fail in the database; the queue must go on working
@Suppress("TooGenericExceptionCaught")
internal suspend fun attempt(onError: (Exception) -> Unit, action: suspend () -> Unit) {
    try {
        action()
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        onError(e)
    }
}
