package com.github.libretube.api

import com.github.libretube.api.obj.Channel
import com.github.libretube.api.obj.ChannelTabResponse
import com.github.libretube.api.obj.CommentsPage
import com.github.libretube.api.obj.DeArrowContent
import com.github.libretube.api.obj.Playlist
import com.github.libretube.api.obj.SearchResult
import com.github.libretube.api.obj.SegmentData
import com.github.libretube.api.obj.StreamItem
import com.github.libretube.api.obj.Streams
import com.github.libretube.util.AccessControl
import com.github.libretube.util.AccessControlStorage
import com.github.libretube.util.InMemoryAccessControlStorage

internal val testAllowedIds = setOf("UC_ALLOWED_1", "UC_ALLOWED_2")

internal fun testAccessControl(
    enabled: () -> Boolean,
    ids: () -> Set<String> = { testAllowedIds },
): AccessControl {
    val storage = InMemoryAccessControlStorage()
    return AccessControl(
        storage =
            object : AccessControlStorage by storage {
                override var allowlistEnabled: Boolean
                    get() = enabled()
                    set(value) {
                        storage.allowlistEnabled = value
                    }
            },
        getAllowedChannelIds = { if (enabled()) ids() else emptySet() },
    )
}

internal class FakeMediaServiceRepository : MediaServiceRepository {
    var streamItems: List<StreamItem> = emptyList()
    var searchResult: SearchResult = SearchResult()
    var searchNextPageResult: SearchResult = SearchResult()
    var searchNextPagesByToken: Map<String, SearchResult> = emptyMap()
    var searchNextPageCalls: Int = 0
    var playlistResult: Playlist = Playlist()
    var playlistNextPageResult: Playlist = Playlist()
    var streamsByVideoId: Map<String, Streams> = emptyMap()
    var channelsById: Map<String, Channel> = emptyMap()
    var channelsByName: Map<String, Channel> = emptyMap()
    var channelTabResponse: ChannelTabResponse = ChannelTabResponse()
    var commentsPage: CommentsPage = CommentsPage()
    var suggestionCalls: Int = 0

    override suspend fun getStreams(videoId: String): Streams = streamsByVideoId.getValue(videoId)

    override suspend fun getComments(videoId: String): CommentsPage = commentsPage

    override suspend fun getSegments(
        videoId: String,
        category: List<String>,
        actionType: List<String>?,
    ): SegmentData = SegmentData()

    override suspend fun getDeArrowContent(videoId: String): DeArrowContent? = null

    override suspend fun getCommentsNextPage(videoId: String, nextPage: String): CommentsPage =
        commentsPage

    override suspend fun getSearchResults(searchQuery: String, filter: String): SearchResult =
        searchResult

    override suspend fun getSearchResultsNextPage(
        searchQuery: String,
        filter: String,
        nextPage: String,
    ): SearchResult {
        searchNextPageCalls++
        return searchNextPagesByToken[nextPage] ?: searchNextPageResult
    }

    override suspend fun getSuggestions(query: String): List<String> {
        suggestionCalls++
        return listOf("global-$query-1", "global-$query-2")
    }

    override suspend fun getChannel(channelId: String): Channel = channelsById.getValue(channelId)

    override suspend fun getChannelTab(data: String, nextPage: String?): ChannelTabResponse =
        channelTabResponse

    override suspend fun getChannelByName(channelName: String): Channel =
        channelsByName.getValue(channelName)

    override suspend fun getChannelNextPage(channelId: String, nextPage: String): Channel =
        channelsById.getValue(channelId)

    override suspend fun getPlaylist(playlistId: String): Playlist = playlistResult

    override suspend fun getPlaylistNextPage(playlistId: String, nextPage: String): Playlist =
        playlistNextPageResult
}
