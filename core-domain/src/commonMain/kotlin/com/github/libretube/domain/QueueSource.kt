package com.github.libretube.domain

import com.github.libretube.api.MediaServiceRepository
import com.github.libretube.api.obj.StreamItem
import com.github.libretube.enums.PlaylistType
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.FlowCollector
import kotlinx.coroutines.flow.flow

/** What the user started from, which goes on after the videos that were already loaded. */
sealed interface QueueSource {
    /** @property type null if it has to be found out */
    data class Playlist(val id: String, val type: PlaylistType? = null) : QueueSource

    data class Channel(val id: String) : QueueSource

    companion object {
        fun of(playlistId: String?, channelId: String? = null): QueueSource? =
            playlistId?.let { Playlist(it) } ?: channelId?.let(::Channel)
    }
}

/** Loads the videos of a source page by page, and fails if one of them can't be loaded. */
fun interface QueueLoader {
    fun pages(source: QueueSource): Flow<List<StreamItem>>
}

internal object RepositoryQueueLoader : QueueLoader {
    /** Channels can have thousands of videos. */
    private const val MAX_CHANNEL_PAGES = 10

    private class Page(val streams: List<StreamItem>, val next: String?)

    override fun pages(source: QueueSource): Flow<List<StreamItem>> = flow {
        // only needed if there is more than one page
        val repository by lazy { MediaServiceRepository.instance }
        when (source) {
            is QueueSource.Playlist -> {
                val type = source.type ?: DomainRuntime.playlistTypeResolver(source.id)
                val first = DomainRuntime.playlistFetcher(source.id, type)
                // those of the user are always whole
                val next = first.nextpage.takeIf { type != PlaylistType.PRIVATE }
                emitPages(Page(first.relatedStreams, next), Int.MAX_VALUE) {
                    val page = repository.getPlaylistNextPage(source.id, it)
                    Page(page.relatedStreams, page.nextpage)
                }
            }
            is QueueSource.Channel -> {
                val first = repository.getChannel(source.id)
                emitPages(Page(first.relatedStreams, first.nextpage), MAX_CHANNEL_PAGES) {
                    val page = repository.getChannelNextPage(source.id, it)
                    Page(page.relatedStreams, page.nextpage)
                }
            }
        }
    }

    private suspend fun FlowCollector<List<StreamItem>>.emitPages(
        first: Page,
        limit: Int,
        load: suspend (String) -> Page,
    ) {
        emit(first.streams)
        var next = first.next
        var count = 1
        while (next != null && count < limit) {
            val token = next
            val page = twice { load(token) }
            emit(page.streams)
            next = page.next
            count++
        }
    }

    /** One lost request must not cut a long playlist short. */
    private suspend fun <T> twice(load: suspend () -> T): T = runCatching {
        load()
    }
        .getOrElse {
            if (it is CancellationException) throw it
            load()
        }
}
