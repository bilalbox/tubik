package com.github.libretube.shared.ui.player

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.github.libretube.api.obj.StreamItem
import com.github.libretube.extensions.move
import com.github.libretube.extensions.toID
import com.github.libretube.repo.WatchStateStore
import com.github.libretube.util.AccessControl
import com.github.libretube.util.PlayingQueue
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

data class QueueState(
    val items: List<StreamItem> = emptyList(),
    val currentId: String? = null,
    val repeatMode: Int = PlayingQueue.REPEAT_MODE_OFF,
)

enum class QueueOrder {
    CREATION_DATE,
    MOST_VIEWS,
    UPLOADER_NAME,
    SHUFFLE,
    REVERSE,
}

internal val StreamItem.videoId: String
    get() = url.orEmpty().toID()

/**
 * The [PlayingQueue] as shown. Videos can be in the queue from before the Allowlist was turned on;
 * those that it hides aren't shown and can't be played, moved, removed or marked from here.
 */
class QueueController(
    private val scope: CoroutineScope,
    private val accessControl: AccessControl,
    watchState: WatchStateStore,
    private val onError: (Exception) -> Unit = {},
) {
    internal val watched = QueueWatchState(scope, watchState, { state.items }, onError)

    var state by mutableStateOf(QueueState())
        private set

    private var loading: Job? = null
    private val onChanged: () -> Unit = { scope.launch { load() } }

    /** Follows the queue until [close]. */
    fun open() {
        // not what was shown last; the Allowlist may have been turned on since then
        state = QueueState(repeatMode = PlayingQueue.repeatMode)
        PlayingQueue.removeOnQueueChangedListener(onChanged)
        PlayingQueue.addOnQueueChangedListener(onChanged)
        load()
    }

    fun close() = PlayingQueue.removeOnQueueChangedListener(onChanged)

    private fun load() {
        loading?.cancel()
        loading = scope.launch {
            attempt(onError) {
                val allowed = accessControl.snapshot()
                val items = allowed.filterStreamItems(PlayingQueue.getStreams())
                val current = PlayingQueue.getCurrent()?.videoId
                state = QueueState(items, current, PlayingQueue.repeatMode)
            }
        }
    }

    /** Where [item] is in the whole queue, or -1 if it isn't shown. */
    private fun indexOf(item: StreamItem): Int {
        if (state.items.none { it.videoId == item.videoId }) return -1
        return PlayingQueue.getStreams().indexOfFirst { it.videoId == item.videoId }
    }

    /** @return whether it can be played */
    fun select(item: StreamItem): Boolean {
        if (indexOf(item) < 0) return false
        PlayingQueue.updateCurrent(item)
        return true
    }

    /** Doesn't remove the current video. */
    fun remove(item: StreamItem) {
        val index = indexOf(item)
        if (index >= 0 && item.videoId != PlayingQueue.getCurrent()?.videoId) {
            PlayingQueue.remove(index)
        }
    }

    /** Puts [item] where [target] is. */
    fun move(item: StreamItem, target: StreamItem) {
        val from = indexOf(item)
        val to = indexOf(target)
        if (from < 0 || to < 0 || from == to) return
        // at once, so that a dragged row doesn't wait for the queue to be loaded again
        val items = state.items.toMutableList()
        val shownFrom = items.indexOfFirst { it.videoId == item.videoId }
        val shownTo = items.indexOfFirst { it.videoId == target.videoId }
        items.move(shownFrom, shownTo)
        state = state.copy(items = items)
        PlayingQueue.move(from, to)
    }

    fun switchRepeatMode() {
        val next = RepeatModes.indexOfFirst { it.first == PlayingQueue.repeatMode } + 1
        PlayingQueue.repeatMode = RepeatModes[next % RepeatModes.size].first
    }

    /** Only keeps the current video. */
    fun clear() {
        val current = PlayingQueue.getCurrent()?.videoId
        PlayingQueue.setStreams(PlayingQueue.getStreams().filter { it.videoId == current })
    }

    fun sort(order: QueueOrder) {
        PlayingQueue.setStreams(
            PlayingQueue.getStreams().sorted(order, PlayingQueue.currentIndex()),
        )
    }
}
