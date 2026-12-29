package com.github.libretube.shared.ui.player

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.github.libretube.api.obj.StreamItem
import com.github.libretube.domain.PlaybackQueue
import com.github.libretube.extensions.move
import com.github.libretube.extensions.toID
import com.github.libretube.repo.WatchStateStore
import com.github.libretube.util.AccessControl
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch

data class QueueState(
    val items: List<StreamItem> = emptyList(),
    val currentId: String? = null,
    val repeatMode: Int = PlaybackQueue.REPEAT_MODE_OFF,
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
 * The [PlaybackQueue] as shown. Videos can be in the queue from before the Allowlist was turned on;
 * those that it hides aren't shown and can't be played, moved, removed or marked from here.
 */
class QueueController(
    private val scope: CoroutineScope,
    private val accessControl: AccessControl,
    watchState: WatchStateStore,
    private val queue: PlaybackQueue = PlaybackQueue.instance,
    private val onError: (Exception) -> Unit = {},
) {
    internal val watched = QueueWatchState(scope, watchState, { state.items }, onError, queue)

    var state by mutableStateOf(QueueState())
        private set

    var repeatMode by queue::repeatMode

    private var following: Job? = null

    /** Follows the queue until [close]. */
    fun open() {
        // not what was shown last; the Allowlist may have been turned on since then
        state = QueueState(repeatMode = queue.repeatMode)
        following?.cancel()
        following = scope.launch {
            queue.contents.collectLatest { contents ->
                attempt(onError) {
                    val items = accessControl.snapshot().filterStreamItems(contents.streams)
                    state = QueueState(items, contents.current?.videoId, queue.repeatMode)
                }
            }
        }
    }

    fun close() {
        following?.cancel()
    }

    private fun shows(item: StreamItem) = state.items.any { it.videoId == item.videoId }

    /** @return whether it can be played */
    fun select(item: StreamItem): Boolean {
        if (!shows(item)) return false
        queue.updateCurrent(item)
        return true
    }

    /** Doesn't remove the current video. */
    fun remove(item: StreamItem) {
        if (!shows(item) || item.videoId == queue.current?.videoId) return
        queue.edit { streams -> streams.filter { it.videoId != item.videoId } }
    }

    /** Puts [item] where [target] is. */
    fun move(item: StreamItem, target: StreamItem) {
        if (!shows(item) || !shows(target) || item.videoId == target.videoId) return
        // at once, so that a dragged row doesn't wait for the queue to be loaded again
        state = state.copy(items = state.items.moved(item, target))
        queue.edit { it.moved(item, target) }
    }

    private fun List<StreamItem>.moved(item: StreamItem, target: StreamItem): List<StreamItem> {
        val from = indexOfFirst { it.videoId == item.videoId }
        val to = indexOfFirst { it.videoId == target.videoId }
        // one of them may have been removed in the meantime
        return if (from < 0 || to < 0) this else toMutableList().apply { move(from, to) }
    }

    fun switchRepeatMode() {
        val next = RepeatModes.indexOfFirst { it.first == repeatMode } + 1
        repeatMode = RepeatModes[next % RepeatModes.size].first
    }

    /** Only keeps the current video. */
    fun clear() {
        val current = queue.current?.videoId
        queue.edit { streams -> streams.filter { it.videoId == current } }
    }

    fun sort(order: QueueOrder) {
        val index = queue.contents.value.currentIndex
        queue.edit { it.sorted(order, index) }
    }
}
