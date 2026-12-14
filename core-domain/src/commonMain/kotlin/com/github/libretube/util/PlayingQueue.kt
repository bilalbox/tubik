package com.github.libretube.util

import com.github.libretube.api.MediaServiceRepository
import com.github.libretube.api.obj.StreamItem
import com.github.libretube.domain.DomainRuntime
import com.github.libretube.enums.PlaylistType
import com.github.libretube.extensions.move
import com.github.libretube.extensions.runCatchingIO
import com.github.libretube.extensions.toID
import com.github.libretube.util.PlayingQueue.queueMode
import java.util.Collections
import java.util.concurrent.CopyOnWriteArraySet
import kotlinx.coroutines.Job

// Preserves legacy PlayingQueue public API while moving into :core-domain.
@Suppress("TooManyFunctions")
object PlayingQueue {
    // queue is a synchronized list to be safely accessible from different coroutine threads
    private val queue = Collections.synchronizedList(mutableListOf<StreamItem>())
    private var currentStream: StreamItem? = null

    private val queueJobs = mutableListOf<Job>()
    private val onQueueChangedListeners = CopyOnWriteArraySet<() -> Unit>()

    fun addOnQueueChangedListener(listener: () -> Unit) {
        onQueueChangedListeners.add(listener)
    }

    fun removeOnQueueChangedListener(listener: () -> Unit) {
        onQueueChangedListeners.remove(listener)
    }

    private fun notifyQueueChanged() {
        onQueueChangedListeners.forEach { it.invoke() }
    }

    /**
     * Current use case of the queue. Do NOT add any offline videos while the [queueMode] is online
     * or vice versa.
     */
    var queueMode: PlayingQueueMode = PlayingQueueMode.ONLINE

    const val REPEAT_MODE_OFF = 0
    const val REPEAT_MODE_ONE = 1
    const val REPEAT_MODE_ALL = 2

    // wrapper around repeatMode provider for compatibility
    var repeatMode: Int
        get() = DomainRuntime.repeatModeReader()
        set(value) {
            DomainRuntime.repeatModeWriter(value)
            notifyQueueChanged()
        }

    private fun clearJobs() {
        queueJobs.forEach {
            it.cancel()
        }
        queueJobs.clear()
    }

    fun clear() {
        clearJobs()
        synchronized(queue) {
            queue.clear()
            currentStream = null
        }
        notifyQueueChanged()
    }

    /**
     * Remove all items after the current [StreamItem] from the queue
     *
     * I.e., the current and all previous streams are kept
     */
    fun clearAfterCurrent() {
        clearJobs()
        synchronized(queue) {
            if (queue.isNotEmpty()) queue.subList(currentIndex() + 1, queue.size).clear()
        }
        notifyQueueChanged()
    }

    // URL-less items have no stable video ID. Retain their structural equality.
    private fun StreamItem.queueKey(): Any = url?.toID()?.takeIf { it.isNotBlank() } ?: this

    /** @param skipExisting Whether to skip the [streamItem] if it's already part of the queue */
    fun add(vararg streamItem: StreamItem, skipExisting: Boolean = false) =
        addAll(streamItem.asList(), skipExisting)

    fun addAll(streams: List<StreamItem>, skipExisting: Boolean = false) {
        synchronized(queue) {
            val ordered = linkedMapOf<Any, StreamItem>()
            for (stream in streams) {
                if (stream.title.isNullOrBlank()) continue
                val key = stream.queueKey()
                if (!skipExisting) ordered.remove(key)
                ordered.putIfAbsent(key, stream)
            }
            if (skipExisting) {
                queue.forEach { ordered.remove(it.queueKey()) }
            } else {
                queue.removeAll { it.queueKey() in ordered }
            }
            queue.addAll(ordered.values)
        }
        notifyQueueChanged()
    }

    fun addAsNext(streamItem: StreamItem) {
        synchronized(queue) {
            val key = streamItem.queueKey()
            if (currentStream?.queueKey() == key) return
            queue.removeAll { it.queueKey() == key }
            val position = if (queue.isEmpty()) 0 else currentIndex() + 1
            queue.add(position, streamItem)
        }
        notifyQueueChanged()
    }

    // return the next item, or if repeating enabled and no video left, the first one of the queue
    fun getNext(): String? =
        synchronized(queue) {
            val nextItem = queue.getOrNull(currentIndex() + 1)
            if (nextItem != null) return nextItem.url?.toID()

            if (repeatMode == REPEAT_MODE_ALL) return queue.firstOrNull()?.url?.toID()

            return null
        }

    // return the previous item, or if repeating enabled and no video left, the last one of the
    // queue
    fun getPrev(): String? =
        synchronized(queue) {
            val prevItem = queue.getOrNull(currentIndex() - 1)
            if (prevItem != null) return prevItem.url?.toID()

            if (repeatMode == REPEAT_MODE_ALL) return queue.lastOrNull()?.url?.toID()

            return null
        }

    fun hasPrev() = getPrev() != null

    fun hasNext() = getNext() != null

    fun updateCurrent(streamItem: StreamItem) {
        synchronized(queue) {
            currentStream = streamItem

            if (!contains(streamItem)) {
                if (!streamItem.title.isNullOrBlank()) {
                    queue.remove(streamItem)
                    queue.add(streamItem)
                }
            }
        }
        notifyQueueChanged()
    }

    fun isNotEmpty() = queue.isNotEmpty()

    fun isEmpty() = queue.isEmpty()

    fun size() = queue.size

    fun currentIndex(): Int =
        synchronized(queue) {
            val key = currentStream?.queueKey()
            queue.indexOfFirst { it.queueKey() == key }.coerceAtLeast(0)
        }

    fun getCurrent(): StreamItem? = synchronized(queue) { currentStream }

    fun contains(streamItem: StreamItem) =
        synchronized(queue) {
            val key = streamItem.queueKey()
            queue.any { it.queueKey() == key }
        }

    // only returns a copy of the queue, no write access
    fun getStreams() = synchronized(queue) { queue.toList() }

    fun setStreams(streams: List<StreamItem>) {
        synchronized(queue) {
            queue.clear()

            queue.addAll(streams.distinctBy { it.queueKey() })
        }
        notifyQueueChanged()
    }

    fun remove(index: Int) {
        synchronized(queue) {
            queue.removeAt(index)
        }
        notifyQueueChanged()
    }

    fun move(from: Int, to: Int) {
        synchronized(queue) {
            queue.move(from, to)
        }
        notifyQueueChanged()
    }

    /**
     * Adds a list of videos to the current queue while updating the position of the current stream
     *
     * @param isMainList whether the videos are part of the list that initially has been used to
     *   start the queue, either from a channel or playlist. If it's false, the current stream won't
     *   be touched, since it's an independent list.
     */
    private fun addToQueueAsync(
        streams: List<StreamItem>,
        currentStreamItem: StreamItem? = null,
        isMainList: Boolean = true,
    ) {
        synchronized(queue) {
            if (!isMainList) {
                addAll(streams)
                return
            }
            val currentStream = currentStreamItem ?: this.currentStream
            // if the stream already got added to the queue earlier, although it's not yet
            // been found in the playlist, remove it and re-add it later
            var reAddStream = true
            if (
                currentStream != null && streams.any { it.url?.toID() == currentStream.url?.toID() }
            ) {
                queue.removeAll { it.url?.toID() == currentStream.url?.toID() }
                reAddStream = false
            }
            // add all new stream items to the queue
            addAll(streams)

            if (currentStream != null && reAddStream) {
                // re-add the stream to the end of the queue
                updateCurrent(currentStream)
            }
        }
    }

    private suspend fun fetchMoreFromPlaylist(
        playlistId: String,
        nextPage: String?,
        isMainList: Boolean,
    ) {
        var playlistNextPage = nextPage
        while (playlistNextPage != null) {
            MediaServiceRepository.instance.getPlaylistNextPage(playlistId, playlistNextPage).run {
                addToQueueAsync(relatedStreams, isMainList = isMainList)
                playlistNextPage = this.nextpage
            }
        }
    }

    fun insertPlaylist(
        playlistId: String,
        playlistType: PlaylistType,
        newCurrentStream: StreamItem?,
    ) = runCatchingIO {
        val playlist = DomainRuntime.playlistFetcher(playlistId, playlistType)
        val isMainList = newCurrentStream != null
        addToQueueAsync(playlist.relatedStreams, newCurrentStream, isMainList)
        if (playlist.nextpage == null) return@runCatchingIO
        fetchMoreFromPlaylist(playlistId, playlist.nextpage, isMainList)
    }
        .let { queueJobs.add(it) }

    private const val MAX_CHANNEL_PAGES = 10

    private suspend fun fetchMoreFromChannel(channelId: String, nextPage: String?) {
        var channelNextPage = nextPage
        var pageIndex = 1
        while (channelNextPage != null && pageIndex < MAX_CHANNEL_PAGES) {
            MediaServiceRepository.instance.getChannelNextPage(channelId, channelNextPage).run {
                addToQueueAsync(relatedStreams)
                channelNextPage = this.nextpage
                pageIndex++
            }
        }
    }

    private fun insertChannel(channelId: String, newCurrentStream: StreamItem) = runCatchingIO {
        val channel = MediaServiceRepository.instance.getChannel(channelId)
        addToQueueAsync(channel.relatedStreams, newCurrentStream)
        if (channel.nextpage == null) return@runCatchingIO
        fetchMoreFromChannel(channelId, channel.nextpage)
    }
        .let { queueJobs.add(it) }

    fun insertByVideoId(videoId: String) = runCatchingIO {
        val streams = MediaServiceRepository.instance.getStreams(videoId.toID())
        add(streams.toStreamItem(videoId))
    }

    fun updateQueue(
        streamItem: StreamItem,
        playlistId: String?,
        channelId: String?,
    ) {
        updateCurrent(streamItem)

        if (playlistId != null) {
            val playlistType = DomainRuntime.playlistTypeResolver(playlistId)
            insertPlaylist(playlistId, playlistType, streamItem)
        } else if (channelId != null) {
            insertChannel(channelId, streamItem)
        }
    }
}

enum class PlayingQueueMode {
    ONLINE,
    OFFLINE,
}
