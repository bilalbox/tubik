package com.github.libretube.api

import androidx.collection.LruCache
import com.github.libretube.api.obj.Channel
import com.github.libretube.api.obj.ChannelTabResponse
import com.github.libretube.api.obj.ChapterSegment
import com.github.libretube.api.obj.CommentsPage
import com.github.libretube.api.obj.DeArrowContent
import com.github.libretube.api.obj.MetaInfo
import com.github.libretube.api.obj.Playlist
import com.github.libretube.api.obj.PreviewFrames
import com.github.libretube.api.obj.SearchResult
import com.github.libretube.api.obj.SegmentData
import com.github.libretube.api.obj.StreamItem
import com.github.libretube.api.obj.Streams
import com.github.libretube.api.obj.Subtitle
import com.github.libretube.api.poToken.PoTokenGenerator
import com.github.libretube.constants.YouTubeUrls.YOUTUBE_FRONTEND_URL
import com.github.libretube.extensions.sha256Sum
import com.github.libretube.extensions.toID
import com.github.libretube.helpers.NewPipeExtractorInstance
import com.github.libretube.player.StreamTransportContext
import com.github.libretube.youtube.YouTubeRuntime
import kotlin.time.toKotlinInstant
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import org.schabi.newpipe.extractor.channel.ChannelInfo
import org.schabi.newpipe.extractor.channel.tabs.ChannelTabInfo
import org.schabi.newpipe.extractor.channel.tabs.ChannelTabs
import org.schabi.newpipe.extractor.comments.CommentsInfo
import org.schabi.newpipe.extractor.exceptions.ExtractionException
import org.schabi.newpipe.extractor.linkhandler.ListLinkHandler
import org.schabi.newpipe.extractor.playlist.PlaylistInfo
import org.schabi.newpipe.extractor.search.SearchInfo
import org.schabi.newpipe.extractor.services.youtube.PoTokenProvider
import org.schabi.newpipe.extractor.stream.StreamInfo
import org.schabi.newpipe.extractor.stream.StreamInfoItem

// Implements the 16-method MediaServiceRepository contract via NewPipeExtractor.
@Suppress("TooManyFunctions", "InjectDispatcher")
class NewPipeMediaServiceRepository(
    private val poTokenProvider: PoTokenProvider = PoTokenGenerator.instance,
    private val httpClient: OkHttpClient = NewPipeExtractorInstance.httpClient,
    private val resolveRecordedUserAgent: (String) -> String? =
        NewPipeExtractorInstance.downloader::recordedUserAgent,
    private val remoteStreamsFetcher: (suspend (String) -> Streams)? = null,
) : MediaServiceRepository {
    private val streamsCache = LruCache<String, Pair<Long, Streams>>(STREAMS_CACHE_MAX_SIZE)

    override fun getStreamTransportContext(videoId: String): StreamTransportContext {
        return StreamTransportContext(
            videoId = videoId,
            userAgent =
                resolveRecordedUserAgent(videoId) ?: StreamTransportContext.DEFAULT_USER_AGENT,
            headers = emptyMap(),
            httpClient = httpClient,
            poTokenProvider = poTokenProvider,
        )
    }

    override fun invalidateStreamsCache(videoId: String) {
        synchronized(streamsCache) {
            streamsCache.remove(videoId)
        }
    }

    override suspend fun getStreams(videoId: String): Streams =
        withContext(Dispatchers.IO) {
            val now = System.currentTimeMillis()
            val cached =
                synchronized(streamsCache) {
                    streamsCache
                        .get(videoId)
                        ?.takeIf { (timestamp, _) -> now - timestamp < STREAMS_CACHE_TTL_MS }
                        ?.second
                }
            if (cached != null) {
                return@withContext cached
            }

            val customFetcher = remoteStreamsFetcher
            if (customFetcher != null) {
                val fetched = customFetcher(videoId)
                synchronized(streamsCache) {
                    streamsCache.put(videoId, now to fetched)
                }
                return@withContext fetched
            }

            val respAsync = async {
                try {
                    StreamInfo.getInfo("$YOUTUBE_FRONTEND_URL/watch?v=$videoId")
                } catch (e: ExtractionException) {
                    val transport = YouTubeRuntime.transportParameters
                    if (!transport.isIntegrityVerified) {
                        throw IllegalStateException(transport.integrityFailureMessage, e)
                    }
                    throw e
                }
            }
            val dislikesAsync = async {
                if (YouTubeRuntime.localRydEnabled()) {
                    runCatching { RetrofitInstance.externalApi.getVotes(videoId).dislikes }
                        .getOrElse { -1L }
                } else {
                    -1L
                }
            }
            val (resp, dislikes) = Pair(respAsync.await(), dislikesAsync.await())

            val streams = buildStreams(resp, dislikes)
            synchronized(streamsCache) {
                streamsCache.put(videoId, now to streams)
            }
            streams
        }

    // Direct 1:1 DTO field mapping from NewPipe StreamInfo.
    @Suppress("LongMethod")
    private fun buildStreams(resp: StreamInfo, dislikes: Long): Streams =
        Streams(
            title = resp.name,
            description = resp.description?.content.orEmpty(),
            uploader = resp.uploaderName,
            uploaderAvatar = resp.uploaderAvatars.maxByOrNull { it.height }?.url,
            uploaderUrl = resp.uploaderUrl?.toID(),
            uploaderVerified = resp.isUploaderVerified,
            uploaderSubscriberCount = resp.uploaderSubscriberCount,
            category = resp.category.orEmpty(),
            views = resp.viewCount,
            likes = resp.likeCount,
            dislikes = dislikes,
            license = resp.licence,
            hls = resp.hlsUrl,
            dash = resp.dashMpdUrl,
            tags = resp.tags,
            metaInfo =
                resp.metaInfo.map {
                    MetaInfo(
                        it.title,
                        it.content.content,
                        it.urls.map { url -> url.toString() },
                        it.urlTexts,
                    )
                },
            visibility = resp.privacy?.name?.lowercase().orEmpty(),
            duration = resp.duration,
            uploadTimestamp = resp.uploadDate?.offsetDateTime()?.toInstant()?.toKotlinInstant(),
            uploaded = resp.uploadDate?.offsetDateTime()?.toEpochSecond()?.times(MILLIS_PER_SECOND),
            thumbnailUrl = resp.thumbnails.maxByOrNull { it.height }?.url.orEmpty(),
            relatedStreams =
                resp.relatedItems.filterIsInstance<StreamInfoItem>().map { item ->
                    item.toStreamItem()
                },
            chapters =
                resp.streamSegments.map {
                    ChapterSegment(
                        title = it.title,
                        image = it.previewUrl.orEmpty(),
                        start = it.startTimeSeconds.toLong(),
                    )
                },
            audioStreams = resp.audioStreams.map { it.toPipedStream() },
            videoStreams = resp.videoOnlyStreams.map { it.toPipedStream().copy(videoOnly = true) },
            previewFrames =
                resp.previewFrames.map {
                    PreviewFrames(
                        it.urls,
                        it.frameWidth,
                        it.frameHeight,
                        it.totalCount,
                        it.durationPerFrame.toLong(),
                        it.framesPerPageX,
                        it.framesPerPageY,
                    )
                },
            subtitles =
                resp.subtitles.map {
                    Subtitle(
                        it.content,
                        it.format?.mimeType,
                        it.displayLanguageName,
                        it.languageTag,
                        it.isAutoGenerated,
                    )
                },
            isShort =
                resp.isShortFormContent ||
                    (resp.videoStreams + resp.videoOnlyStreams).firstOrNull()?.let {
                        it.height > it.width
                    } ?: false,
            serverAbrStreamingUrl = null,
            videoPlaybackUstreamerConfig = null,
        )

    override suspend fun getSegments(
        videoId: String,
        category: List<String>,
        actionType: List<String>?,
    ): SegmentData =
        RetrofitInstance.externalApi
            .getSegments(
                videoId.sha256Sum().substring(0, HASH_PREFIX_LENGTH),
                category,
                actionType,
            )
            .first { it.videoID == videoId }

    override suspend fun getDeArrowContent(videoId: String): DeArrowContent? =
        runCatching {
                RetrofitInstance.externalApi.getDeArrowContent(
                    videoId.sha256Sum().substring(0, HASH_PREFIX_LENGTH),
                )
            }
            .getOrDefault(emptyMap())[videoId]
            ?.let { value ->
                value.copy(
                    thumbnails =
                        value.thumbnails.map { thumbnail ->
                            thumbnail.takeIf { it.original }
                                ?: thumbnail.copy(
                                    thumbnail =
                                        "$DEARROW_THUMBNAIL_URL?videoID=$videoId&time=${thumbnail.timestamp}",
                                )
                        },
                )
            }

    override suspend fun getSearchResults(searchQuery: String, filter: String): SearchResult {
        val queryHandler =
            NewPipeExtractorInstance.extractor.searchQHFactory.fromQuery(
                searchQuery,
                listOf(filter),
                null,
            )
        val searchInfo = SearchInfo.getInfo(NewPipeExtractorInstance.extractor, queryHandler)

        return SearchResult(
            items = searchInfo.relatedItems.mapNotNull { it.toContentItem() },
            nextpage = searchInfo.nextPage?.toNextPageString(),
            suggestion = searchInfo.searchSuggestion,
            corrected = searchInfo.isCorrectedSearch,
        )
    }

    override suspend fun getSearchResultsNextPage(
        searchQuery: String,
        filter: String,
        nextPage: String,
    ): SearchResult {
        val queryHandler =
            NewPipeExtractorInstance.extractor.searchQHFactory.fromQuery(
                searchQuery,
                listOf(filter),
                null,
            )
        val searchInfo =
            SearchInfo.getMoreItems(
                NewPipeExtractorInstance.extractor,
                queryHandler,
                nextPage.toPage(),
            )
        return SearchResult(
            items = searchInfo.items.mapNotNull { it.toContentItem() },
            nextpage = searchInfo.nextPage?.toNextPageString(),
        )
    }

    override suspend fun getSuggestions(query: String): List<String> {
        return NewPipeExtractorInstance.extractor.suggestionExtractor.suggestionList(query)
    }

    private suspend fun getLatestVideos(channelInfo: ChannelInfo): Pair<List<StreamItem>, String?> {
        val relatedTab =
            channelInfo.tabs.find { it.contentFilters.contains(ChannelTabs.VIDEOS) }
                ?: return emptyList<StreamItem>() to null

        val relatedStreamsResp = getChannelTab(relatedTab.toTabDataString())
        return relatedStreamsResp.content.map { it.toStreamItem() } to relatedStreamsResp.nextpage
    }

    override suspend fun getChannel(channelId: String): Channel {
        val channelUrl = "$YOUTUBE_FRONTEND_URL/channel/$channelId"
        val channelInfo = ChannelInfo.getInfo(NewPipeExtractorInstance.extractor, channelUrl)

        val channel = channelInfo.toChannel()
        val relatedVideos = getLatestVideos(channelInfo)
        channel.relatedStreams = relatedVideos.first
        channel.nextpage = relatedVideos.second

        return channel
    }

    override suspend fun getChannelTab(data: String, nextPage: String?): ChannelTabResponse {
        val linkListHandler = data.toListLinkHandler()

        val (items, newNextPage) =
            if (nextPage == null) {
                val resp =
                    ChannelTabInfo.getInfo(NewPipeExtractorInstance.extractor, linkListHandler)
                resp.relatedItems to resp.nextPage
            } else {
                val resp =
                    ChannelTabInfo.getMoreItems(
                        NewPipeExtractorInstance.extractor,
                        linkListHandler,
                        nextPage.toPage(),
                    )
                resp.items to resp.nextPage
            }

        return ChannelTabResponse(
            content = items.mapNotNull { it.toContentItem() },
            nextpage = newNextPage?.toNextPageString(),
        )
    }

    override suspend fun getChannelByName(channelName: String): Channel {
        val channelUrl = "$YOUTUBE_FRONTEND_URL/c/$channelName"
        val channelInfo = ChannelInfo.getInfo(NewPipeExtractorInstance.extractor, channelUrl)

        val channel = channelInfo.toChannel()
        val relatedVideos = getLatestVideos(channelInfo)
        channel.relatedStreams = relatedVideos.first
        channel.nextpage = relatedVideos.second

        return channel
    }

    override suspend fun getChannelNextPage(channelId: String, nextPage: String): Channel {
        val url = "$YOUTUBE_FRONTEND_URL/channel/$channelId/videos"
        val listLinkHandler = ListLinkHandler(url, url, channelId, listOf("videos"), "")
        val tab = getChannelTab(listLinkHandler.toTabDataString(), nextPage)
        return Channel(
            relatedStreams = tab.content.map { it.toStreamItem() },
            nextpage = tab.nextpage,
        )
    }

    override suspend fun getPlaylist(playlistId: String): Playlist {
        val playlistUrl = "$YOUTUBE_FRONTEND_URL/playlist?list=$playlistId"
        val playlistInfo = PlaylistInfo.getInfo(playlistUrl)

        return playlistInfo.toPlaylist()
    }

    override suspend fun getPlaylistNextPage(playlistId: String, nextPage: String): Playlist {
        val playlistUrl = "$YOUTUBE_FRONTEND_URL/playlist?list=$playlistId"
        val playlistInfo =
            PlaylistInfo.getMoreItems(
                NewPipeExtractorInstance.extractor,
                playlistUrl,
                nextPage.toPage(),
            )

        return Playlist(
            relatedStreams = playlistInfo.items.map { it.toStreamItem() },
            nextpage = playlistInfo.nextPage?.toNextPageString(),
        )
    }

    override suspend fun getComments(videoId: String): CommentsPage {
        val url = "$YOUTUBE_FRONTEND_URL/watch?v=$videoId"
        val commentsInfo = CommentsInfo.getInfo(url)

        return CommentsPage(
            nextpage = commentsInfo.nextPage?.toNextPageString(),
            disabled = commentsInfo.isCommentsDisabled,
            commentCount = commentsInfo.commentsCount.toLong(),
            comments = commentsInfo.relatedItems.map { it.toComment() },
        )
    }

    override suspend fun getCommentsNextPage(videoId: String, nextPage: String): CommentsPage {
        val url = "$YOUTUBE_FRONTEND_URL/watch?v=$videoId"
        val commentsInfo =
            CommentsInfo.getMoreItems(
                NewPipeExtractorInstance.extractor,
                url,
                nextPage.toPage(),
            )

        return CommentsPage(
            nextpage = commentsInfo.nextPage?.toNextPageString(),
            comments = commentsInfo.items.map { it.toComment() },
        )
    }

    companion object {
        private const val STREAMS_CACHE_MAX_SIZE = 30
        private const val STREAMS_CACHE_TTL_MS = 10 * 60 * 1000L // 10 minutes
        private const val MILLIS_PER_SECOND = 1000L
        private const val HASH_PREFIX_LENGTH = 4

        private const val DEARROW_THUMBNAIL_URL =
            "https://dearrow-thumb.ajay.app/api/v1/getThumbnail"
    }
}
