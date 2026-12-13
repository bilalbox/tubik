package com.github.libretube.shared.ui.app

import com.github.libretube.api.MediaServiceRepository
import com.github.libretube.api.obj.Playlist
import com.github.libretube.api.obj.StreamItem
import com.github.libretube.api.obj.WatchHistoryEntry
import com.github.libretube.api.obj.WatchHistoryEntryMetadata
import com.github.libretube.api.obj.toSeries
import com.github.libretube.constants.PreferenceKeys
import com.github.libretube.constants.WatchedRule
import com.github.libretube.data.settings.SettingsStore
import com.github.libretube.db.obj.Series
import com.github.libretube.extensions.toID
import com.github.libretube.repo.SeriesRepository
import com.github.libretube.repo.UserDataRepository
import com.github.libretube.repo.isFollowed
import com.github.libretube.repo.unfollow
import com.github.libretube.shared.ui.browse.ChannelOption
import com.github.libretube.shared.ui.browse.ChannelOptionsState
import com.github.libretube.shared.ui.browse.PlaylistOption
import com.github.libretube.shared.ui.browse.VideoOption
import com.github.libretube.shared.ui.browse.VideoOptionsState
import com.github.libretube.shared.ui.browse.playlistOptions
import com.github.libretube.shared.ui.browse.videoOptions
import com.github.libretube.shared.ui.playlist.PlaylistDialog
import com.github.libretube.util.ChannelSettingSet
import com.github.libretube.util.PlayingQueue
import com.github.libretube.util.PlayingQueueMode
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** Policy controlling whether watch progress and watch history are tracked. */
data class VideoWatchPolicy(
    val tracksWatching: () -> Boolean,
    val watchHistoryEnabled: () -> Boolean = tracksWatching,
) {
    companion object {
        private val ActiveWatchPositions = setOf("always", "videos", "audio")

        /** Derives the watch-tracking policy from [settings], matching Android's `PlayerHelper`. */
        fun fromSettings(settings: SettingsStore): VideoWatchPolicy {
            val watchHistory = { settings.getBoolean(PreferenceKeys.WATCH_HISTORY_TOGGLE, true) }
            val watchPositionsAny = {
                settings.getString(PreferenceKeys.WATCH_POSITIONS, "always") in ActiveWatchPositions
            }
            return VideoWatchPolicy(
                tracksWatching = { watchPositionsAny() || watchHistory() },
                watchHistoryEnabled = watchHistory,
            )
        }
    }
}

/** Platform callbacks invoked by [DefaultVideoActions]. */
data class VideoActionCallbacks(
    val onPlayBackground: (videoId: String, playlistId: String?) -> Unit,
    val onAddToPlaylist: (StreamItem) -> Unit,
    val onDownload: (videoId: String) -> Unit,
    val onShare: (videoId: String, title: String?, thumbnail: String?) -> Unit,
    val onError: suspend (Throwable) -> Unit = {},
    val onWatchedChanged: () -> Unit = {},
)

/** Queue port used by [DefaultVideoActions] and [DefaultPlaylistActions]. */
data class QueuePort(
    val isNotEmpty: () -> Boolean = { PlayingQueue.isNotEmpty() },
    val isOnline: () -> Boolean = {
        PlayingQueue.isNotEmpty() && PlayingQueue.queueMode == PlayingQueueMode.ONLINE
    },
    val currentVideoId: () -> String? = { PlayingQueue.getCurrent()?.url?.toID() },
    val addAsNext: (StreamItem) -> Unit = { PlayingQueue.addAsNext(it) },
    val add: (StreamItem) -> Unit = { PlayingQueue.add(it) },
)

/** Watch history and position persistence port used by [DefaultVideoActions]. */
data class WatchHistoryPort(
    val getWatchPosition: suspend (videoId: String) -> Long? = {
        UserDataRepository.instance.getWatchPosition(it)
    },
    val addToWatchHistory: suspend (WatchHistoryEntry) -> Unit = {
        UserDataRepository.instance.addToWatchHistory(it)
    },
    val updateWatchHistoryEntry: suspend (WatchHistoryEntryMetadata) -> Unit = {
        UserDataRepository.instance.updateWatchHistoryEntry(it)
    },
    val removeFromWatchHistory: suspend (videoId: String) -> Unit = {
        UserDataRepository.instance.removeFromWatchHistory(it)
    },
)

/** Shared [VideoActionsPort] implementation used by Android and Desktop. */
class DefaultVideoActions(
    private val item: StreamItem,
    private val playlistId: String? = null,
    private val callbacks: VideoActionCallbacks,
    private val watchPolicy: VideoWatchPolicy,
    private val io: CoroutineDispatcher = Dispatchers.IO,
    private val queue: QueuePort = QueuePort(),
    private val watchHistory: WatchHistoryPort = WatchHistoryPort(),
) : VideoActionsPort {
    private val videoId = item.url.orEmpty().toID()

    override suspend fun options(): List<VideoOption> {
        val tracksWatching = watchPolicy.tracksWatching()
        val position =
            if (tracksWatching) {
                withContext(io) {
                    runCatching { watchHistory.getWatchPosition(videoId) }
                        .onFailure { if (it is CancellationException) throw it }
                        .getOrNull()
                }
            } else {
                null
            }
        return videoOptions(
            VideoOptionsState(
                isLive = item.isLive,
                isCurrent = queue.currentVideoId() == videoId,
                hasOnlineQueue = queue.isOnline(),
                tracksWatching = tracksWatching,
                hasPosition = position != null,
                isWatched = position != null && WatchedRule.isVideoWatched(position, item.duration),
            ),
        )
    }

    /** @return whether the video is watched now, or null if [option] doesn't change that */
    override suspend fun run(option: VideoOption): Boolean? {
        var isWatched: Boolean? = null
        when (option) {
            VideoOption.PLAY_ON_BACKGROUND -> callbacks.onPlayBackground(videoId, playlistId)
            VideoOption.ADD_TO_PLAYLIST -> callbacks.onAddToPlaylist(item)
            VideoOption.DOWNLOAD -> callbacks.onDownload(videoId)
            VideoOption.SHARE -> callbacks.onShare(videoId, item.title, item.thumbnail)
            VideoOption.PLAY_NEXT -> queue.addAsNext(item)
            VideoOption.ADD_TO_QUEUE -> queue.add(item)
            VideoOption.MARK_WATCHED -> {
                markWatched()
                isWatched = true
            }
            VideoOption.MARK_UNWATCHED -> {
                markUnwatched()
                isWatched = false
            }
        }
        if (isWatched != null) callbacks.onWatchedChanged()
        return isWatched
    }

    private suspend fun markWatched() {
        withContext(io) {
            if (watchPolicy.watchHistoryEnabled()) {
                runCatching {
                    watchHistory.addToWatchHistory(item.toWatchHistoryEntry(Long.MAX_VALUE))
                }
                    .onFailure { if (it is CancellationException) throw it }
            }
            watchHistory.updateWatchHistoryEntry(
                WatchHistoryEntryMetadata(
                    videoId = videoId,
                    addedDate = -1,
                    finished = true,
                    positionMillis = Long.MAX_VALUE,
                ),
            )
        }
    }

    private suspend fun markUnwatched() {
        withContext(io) {
            runCatching { watchHistory.removeFromWatchHistory(videoId) }
                .onFailure {
                    if (it is CancellationException) throw it
                    callbacks.onError(it)
                }
        }
    }
}

/** Platform callbacks invoked by [DefaultChannelActions]. */
data class ChannelActionCallbacks(
    val onShare: (ChannelRef) -> Unit,
    val onPlayLatest: (videoId: String, channelId: String, audioOnly: Boolean) -> Unit,
    val onAddToGroup: () -> Unit,
    val onFeedScopeChanged: (seriesOnly: Boolean) -> Unit,
    val onAudioOnlyChanged: (audioOnly: Boolean) -> Unit,
    val onNoUploads: () -> Unit = {},
    val onFetchError: (Throwable) -> Unit = {},
)

/** Per-channel toggle store port used by [DefaultChannelActions]. */
data class ChannelSettingsPort(
    val isSeriesOnly: (channelId: String) -> Boolean = {
        ChannelSettingSet.seriesOnlyFeedScope.isEnabled(it)
    },
    val setSeriesOnly: (channelId: String, enabled: Boolean) -> Unit = { id, enabled ->
        ChannelSettingSet.seriesOnlyFeedScope.set(id, enabled)
    },
    val isAudioOnly: (channelId: String) -> Boolean = {
        ChannelSettingSet.audioOnlyDefault.isEnabled(it)
    },
    val setAudioOnly: (channelId: String, enabled: Boolean) -> Unit = { id, enabled ->
        ChannelSettingSet.audioOnlyDefault.set(id, enabled)
    },
)

/** Shared [ChannelActionsPort] implementation used by Android and Desktop. */
class DefaultChannelActions(
    private val channel: ChannelRef,
    private val isSubscribed: Boolean,
    private val callbacks: ChannelActionCallbacks,
    private val io: CoroutineDispatcher = Dispatchers.IO,
    private val fetchLatestVideoId: suspend (channelId: String) -> String? = { id ->
        MediaServiceRepository.instance.getChannel(id).relatedStreams.firstOrNull()?.url?.toID()
    },
    private val settings: ChannelSettingsPort = ChannelSettingsPort(),
) : ChannelActionsPort {
    override fun state(): ChannelOptionsState =
        ChannelOptionsState(
            isSubscribed = isSubscribed,
            isSeriesOnly = settings.isSeriesOnly(channel.id),
            isAudioOnly = settings.isAudioOnly(channel.id),
        )

    override suspend fun run(option: ChannelOption) {
        when (option) {
            ChannelOption.SHARE -> callbacks.onShare(channel)
            ChannelOption.PLAY_LATEST -> playLatest(audioOnly = false)
            ChannelOption.PLAY_ON_BACKGROUND -> playLatest(audioOnly = true)
            ChannelOption.ADD_TO_GROUP -> callbacks.onAddToGroup()
            ChannelOption.FEED_SCOPE -> {
                val seriesOnly = !state().isSeriesOnly
                settings.setSeriesOnly(channel.id, seriesOnly)
                callbacks.onFeedScopeChanged(seriesOnly)
            }
            ChannelOption.AUDIO_ONLY_DEFAULT -> {
                val audioOnly = !state().isAudioOnly
                settings.setAudioOnly(channel.id, audioOnly)
                callbacks.onAudioOnlyChanged(audioOnly)
            }
        }
    }

    private suspend fun playLatest(audioOnly: Boolean) {
        val videoId =
            withContext(io) {
                runCatching { fetchLatestVideoId(channel.id) }
                    .onFailure {
                        if (it is CancellationException) throw it
                        callbacks.onFetchError(it)
                    }
                    .getOrNull()
            }
        if (videoId.isNullOrBlank()) {
            callbacks.onNoUploads()
            return
        }
        callbacks.onPlayLatest(videoId, channel.id, audioOnly)
    }
}

/** Platform callbacks invoked by [DefaultPlaylistActions]. */
data class PlaylistActionCallbacks(
    val onPlayBackground: suspend (PlaylistRef) -> Unit,
    val onAddToQueue: suspend (PlaylistRef) -> Unit,
    val onClone: suspend (playlistId: String) -> Unit,
    val onShare: (PlaylistRef) -> Unit,
    val onDownload: (PlaylistRef) -> Unit,
    val onPlaylistDialog: (PlaylistDialog) -> Unit,
)

/** Series follow/unfollow port used by [DefaultPlaylistActions]. */
data class SeriesFollowPort(
    val isFollowed: suspend (playlistId: String) -> Boolean? = {
        SeriesRepository.instance.isFollowed(it)
    },
    val follow: suspend (Series) -> Unit = { SeriesRepository.instance.follow(it) },
    val unfollow: suspend (playlistId: String) -> Unit = {
        SeriesRepository.instance.unfollow(it)
    },
)

/** Shared [PlaylistActionsPort] implementation used by Android and Desktop. */
class DefaultPlaylistActions(
    private val playlist: PlaylistRef,
    private val callbacks: PlaylistActionCallbacks,
    private val io: CoroutineDispatcher = Dispatchers.IO,
    private val hasQueue: () -> Boolean = { PlayingQueue.isNotEmpty() },
    private val series: SeriesFollowPort = SeriesFollowPort(),
    private val fetchRemotePlaylist: suspend (String) -> Playlist = {
        MediaServiceRepository.instance.getPlaylist(it)
    },
) : PlaylistActionsPort {
    override suspend fun isFollowed(): Boolean? =
        withContext(io) {
            runCatching { series.isFollowed(playlist.id) }
                .onFailure { if (it is CancellationException) throw it }
                .getOrNull()
        }

    override fun options(isFollowed: Boolean?): List<PlaylistOption> =
        playlistOptions(playlist.type, isFollowed, hasQueue())

    override suspend fun run(option: PlaylistOption) {
        when (option) {
            PlaylistOption.PLAY_ON_BACKGROUND -> callbacks.onPlayBackground(playlist)
            PlaylistOption.ADD_TO_QUEUE -> callbacks.onAddToQueue(playlist)
            PlaylistOption.CLONE -> callbacks.onClone(playlist.id)
            PlaylistOption.SHARE -> callbacks.onShare(playlist)
            PlaylistOption.DELETE -> callbacks.onPlaylistDialog(PlaylistDialog.Delete(playlist.id))
            PlaylistOption.RENAME ->
                callbacks.onPlaylistDialog(PlaylistDialog.Rename(playlist.id, playlist.name))
            PlaylistOption.CHANGE_DESCRIPTION ->
                callbacks.onPlaylistDialog(
                    PlaylistDialog.Describe(playlist.id, playlist.description),
                )
            PlaylistOption.DOWNLOAD -> callbacks.onDownload(playlist)
            PlaylistOption.EXPORT ->
                callbacks.onPlaylistDialog(PlaylistDialog.Export(playlist.id, playlist.name))
            PlaylistOption.UNFOLLOW -> withContext(io) { series.unfollow(playlist.id) }
            PlaylistOption.FOLLOW ->
                withContext(io) {
                    runCatching { fetchRemotePlaylist(playlist.id) }
                        .onFailure { if (it is CancellationException) throw it }
                        .onSuccess { series.follow(it.toSeries(playlist.id)) }
                }
        }
    }
}
