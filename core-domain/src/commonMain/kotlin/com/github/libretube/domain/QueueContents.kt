package com.github.libretube.domain

import com.github.libretube.api.obj.StreamItem
import com.github.libretube.extensions.toID

/**
 * The videos lined up around the current one. No video is in it twice.
 *
 * @property id another one for each queue the user starts
 * @property revision changes with everything that is shown about the queue, also with what isn't in
 *   here, such as repeating
 */
data class QueueContents(
    val streams: List<StreamItem> = emptyList(),
    val current: StreamItem? = null,
    val id: Int = 0,
    internal val revision: Int = 0,
) {
    val currentId: String?
        get() = current?.videoId

    /** 0 if the current video isn't in the queue. */
    val currentIndex: Int
        get() {
            val key = current?.queueKey
            return streams.indexOfFirst { it.queueKey == key }.coerceAtLeast(0)
        }

    internal val isAtEnd: Boolean
        get() = currentIndex >= streams.lastIndex

    /** @param skipsExisting whether videos stay where they are, instead of moving to the end */
    internal fun adding(items: List<StreamItem>, skipsExisting: Boolean): QueueContents {
        val added = linkedMapOf<Any, StreamItem>()
        for (item in items) {
            if (item.title.isNullOrBlank()) continue
            if (!skipsExisting) added.remove(item.queueKey)
            added.putIfAbsent(item.queueKey, item)
        }
        if (skipsExisting) {
            streams.forEach { added.remove(it.queueKey) }
            return copy(streams = streams + added.values)
        }
        return copy(streams = streams.filter { it.queueKey !in added } + added.values)
    }

    internal fun addingNext(item: StreamItem): QueueContents {
        if (current?.queueKey == item.queueKey) return this
        val others = copy(streams = streams.filter { it.queueKey != item.queueKey })
        val position = if (others.streams.isEmpty()) 0 else others.currentIndex + 1
        return copy(streams = others.streams.toMutableList().apply { add(position, item) })
    }

    internal fun playing(item: StreamItem): QueueContents {
        val isIn = streams.any { it.queueKey == item.queueKey }
        val added = if (isIn || item.title.isNullOrBlank()) emptyList() else listOf(item)
        return copy(streams = streams + added, current = item)
    }

    internal fun withoutUpcoming() = copy(streams = streams.take(currentIndex + 1))

    internal fun containing(items: List<StreamItem>) =
        copy(streams = items.distinctBy { it.queueKey })
}

private val StreamItem.videoId: String?
    get() = url?.toID()?.takeIf { it.isNotBlank() }

/** Items without a URL have no ID, and are only the same if everything about them is. */
private val StreamItem.queueKey: Any
    get() = videoId ?: this
