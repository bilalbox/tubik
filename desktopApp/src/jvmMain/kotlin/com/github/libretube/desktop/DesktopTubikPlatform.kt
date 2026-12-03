package com.github.libretube.desktop

import com.github.libretube.api.MediaServiceRepository
import com.github.libretube.api.obj.StreamItem
import com.github.libretube.api.obj.WatchHistoryEntryMetadata
import com.github.libretube.api.obj.toSeries
import com.github.libretube.constants.WatchedRule
import com.github.libretube.data.settings.SettingsStore
import com.github.libretube.extensions.toID
import com.github.libretube.repo.SeriesRepository
import com.github.libretube.repo.UserDataRepository
import com.github.libretube.repo.isFollowed
import com.github.libretube.repo.unfollow
import com.github.libretube.shared.ui.app.ChannelActionsPort
import com.github.libretube.shared.ui.app.ChannelRef
import com.github.libretube.shared.ui.app.ItemActions
import com.github.libretube.shared.ui.app.Notice
import com.github.libretube.shared.ui.app.Outside
import com.github.libretube.shared.ui.app.PlatformText
import com.github.libretube.shared.ui.app.PlayRequest
import com.github.libretube.shared.ui.app.PlaylistActionsPort
import com.github.libretube.shared.ui.app.PlaylistRef
import com.github.libretube.shared.ui.app.TubikPlatform
import com.github.libretube.shared.ui.app.VideoActionsPort
import com.github.libretube.shared.ui.browse.ChannelOption
import com.github.libretube.shared.ui.browse.ChannelOptionsState
import com.github.libretube.shared.ui.browse.PlaylistOption
import com.github.libretube.shared.ui.browse.VideoOption
import com.github.libretube.shared.ui.browse.VideoOptionsState
import com.github.libretube.shared.ui.browse.playlistOptions
import com.github.libretube.shared.ui.browse.videoOptions
import com.github.libretube.shared.ui.feed.VideoLabelKind
import com.github.libretube.shared.ui.video.VideoFormat
import com.github.libretube.util.ChannelSettingSet
import com.github.libretube.util.PlayingQueue
import java.awt.Desktop
import java.awt.Toolkit
import java.awt.datatransfer.StringSelection
import java.net.URI
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import java.util.Locale
import kotlin.math.abs
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

internal const val PlaybackLater = "Playback arrives in a later build"
private val HtmlTag = Regex("<[^>]+>")
private const val Billion = 1_000_000_000.0
private const val Million = 1_000_000.0
private const val Thousand = 1_000.0
private const val DaysPerYear = 365
private const val DaysPerMonth = 30
private const val DaysPerWeek = 7
private const val YoutubePlaylistIdLength = 34

/** The shared screens on desktop; Screen Pin is absent (ADR-0006). */
class DesktopTubikPlatform(
    private val settingsStore: SettingsStore,
    val notices: DesktopOutside,
    io: CoroutineDispatcher = Dispatchers.IO,
    private val onPlay: (PlayRequest) -> Unit = { notices.notify(PlaybackLater) },
    onDownload: (String) -> Unit = { notices.notify(PlaybackLater) },
    onPlaylistDownload: (PlaylistRef) -> Unit = { notices.notify(PlaybackLater) },
) : TubikPlatform {
    override val settings: SettingsStore
        get() = settingsStore

    override val format = DesktopVideoFormat()
    override val actions = DesktopItemActions(notices, io, onDownload, onPlaylistDownload)
    override val text = DesktopText()
    override val outside: Outside
        get() = notices

    override val showsDownloadsTab = true

    override fun play(request: PlayRequest) = onPlay(request)

    override suspend fun videoLabel(videoId: String): VideoLabelKind? = null
}

class DesktopOutside(private val onNotice: (String) -> Unit) : Outside {
    override fun copy(text: String) {
        Toolkit.getDefaultToolkit().systemClipboard.setContents(StringSelection(text), null)
        onNotice("Copied")
    }

    override fun openLink(url: String) {
        runCatching { Desktop.getDesktop().browse(URI(url)) }
            .onFailure { onNotice(it.message ?: "Could not open link") }
    }

    override fun showImage(url: String) = openLink(url)

    override fun notify(notice: Notice) =
        onNotice(
            when (notice) {
                Notice.MUSIC_REMOVAL_ON -> "Music Removal on for this channel"
                Notice.MUSIC_REMOVAL_OFF -> "Music Removal off for this channel"
                Notice.SERVER_ERROR -> "Server error"
            },
        )

    override fun notify(message: String) = onNotice(message)
}

class DesktopText(private val format: DesktopVideoFormat = DesktopVideoFormat()) : PlatformText {
    override fun viewsAndAge(views: Long, uploaded: Long, uploader: String?): String {
        val parts = buildList {
            if (views >= 0) add(format.formatCount(views) + " views")
            if (uploaded > 0) add(format.formatAge(uploaded))
            if (!uploader.isNullOrBlank()) add(uploader)
        }
        return parts.joinToString(" • ")
    }

    override fun plainText(html: String) = html.replace(HtmlTag, "").trim()

    override fun videoIdFromLink(text: String): String? = youtubeVideoId(text)

    override fun startSecondsOfLink(text: String): Long = youtubeStartSeconds(text)
}

internal fun youtubeVideoId(text: String): String? {
    val uri = runCatching { URI(text) }.getOrNull()
    val host = uri?.host
    return when {
        uri == null || host == null -> null
        host.endsWith("youtu.be") -> uri.path.trim('/').ifBlank { null }
        host.contains("youtube.com") || host.contains("piped.video") -> queryParam(uri, "v")
        else -> null
    }
}

internal fun youtubeStartSeconds(text: String): Long {
    val uri = runCatching { URI(text) }.getOrNull()
    val raw = uri?.let { queryParam(it, "t") }
    return raw?.removeSuffix("s")?.toLongOrNull() ?: 0L
}

private fun queryParam(uri: URI, name: String): String? =
    uri.query
        ?.split('&')
        ?.mapNotNull { part ->
            val eq = part.indexOf('=')
            if (eq > 0 && part.substring(0, eq) == name) part.substring(eq + 1) else null
        }
        ?.firstOrNull()

class DesktopVideoFormat : VideoFormat {
    private val date =
        DateTimeFormatter.ofLocalizedDate(FormatStyle.MEDIUM).withLocale(Locale.getDefault())

    override fun formatCount(count: Long): String {
        val abs = abs(count).toDouble()
        return when {
            abs >= Billion -> String.format(Locale.getDefault(), "%.1fB", count / Billion)
            abs >= Million -> String.format(Locale.getDefault(), "%.1fM", count / Million)
            abs >= Thousand -> String.format(Locale.getDefault(), "%.1fK", count / Thousand)
            else -> count.toString()
        }
    }

    override fun formatFullCount(count: Long) = "%,d".format(Locale.getDefault(), count)

    override fun formatAge(millis: Long): String {
        val seconds = ((System.currentTimeMillis() - millis) / 1000).coerceAtLeast(0)
        val minutes = seconds / 60
        val hours = minutes / 60
        val days = hours / 24
        return when {
            days >= DaysPerYear -> "${days / DaysPerYear} years ago"
            days >= DaysPerMonth -> "${days / DaysPerMonth} months ago"
            days >= DaysPerWeek -> "${days / DaysPerWeek} weeks ago"
            days >= 1 -> "$days days ago"
            hours >= 1 -> "$hours hours ago"
            minutes >= 1 -> "$minutes minutes ago"
            else -> "just now"
        }
    }

    override fun formatDate(millis: Long): String =
        Instant.ofEpochMilli(millis).atZone(ZoneId.systemDefault()).toLocalDate().format(date)

    override fun details(item: StreamItem) =
        DesktopText(this).viewsAndAge(item.views ?: -1, item.uploaded, item.uploaderName)
}

class DesktopItemActions(
    private val notices: DesktopOutside,
    private val io: CoroutineDispatcher,
    private val onDownload: (String) -> Unit = { notices.notify(PlaybackLater) },
    private val onPlaylistDownload: (PlaylistRef) -> Unit = { notices.notify(PlaybackLater) },
) : ItemActions {
    override fun video(item: StreamItem, playlistId: String?): VideoActionsPort =
        DesktopVideoActions(item, notices, io, onDownload)

    override fun channel(
        channel: ChannelRef,
        isSubscribed: Boolean,
        onAddToGroup: () -> Unit,
    ): ChannelActionsPort = DesktopChannelActions(channel, isSubscribed, onAddToGroup, notices)

    override fun playlist(playlist: PlaylistRef): PlaylistActionsPort =
        DesktopPlaylistActions(playlist, notices, io, onPlaylistDownload)

    override fun createPlaylist() = notices.notify("Creating playlists arrives in a later build")
}

private class DesktopVideoActions(
    private val item: StreamItem,
    private val notices: DesktopOutside,
    private val io: CoroutineDispatcher,
    private val onDownload: (String) -> Unit,
) : VideoActionsPort {
    private val videoId = item.url.orEmpty().toID()

    override suspend fun options(): List<VideoOption> {
        val position = withContext(io) { UserDataRepository.instance.getWatchPosition(videoId) }
        return videoOptions(
            VideoOptionsState(
                isLive = item.isLive,
                isCurrent = PlayingQueue.getCurrent()?.url?.toID() == videoId,
                hasOnlineQueue = PlayingQueue.isNotEmpty(),
                tracksWatching = true,
                hasPosition = position != null,
                isWatched = position != null && WatchedRule.isVideoWatched(position, item.duration),
            ),
        )
    }

    override suspend fun run(option: VideoOption): Boolean? {
        var isWatched: Boolean? = null
        when (option) {
            VideoOption.PLAY_ON_BACKGROUND,
            VideoOption.ADD_TO_PLAYLIST -> notices.notify(PlaybackLater)
            VideoOption.DOWNLOAD -> onDownload(videoId)
            VideoOption.PLAY_NEXT -> PlayingQueue.addAsNext(item)
            VideoOption.ADD_TO_QUEUE -> PlayingQueue.add(item)
            VideoOption.SHARE -> notices.copy("https://www.youtube.com/watch?v=$videoId")
            VideoOption.MARK_WATCHED -> {
                withContext(io) {
                    UserDataRepository.instance.addToWatchHistory(
                        item.toWatchHistoryEntry(Long.MAX_VALUE),
                    )
                    UserDataRepository.instance.updateWatchHistoryEntry(
                        WatchHistoryEntryMetadata(
                            videoId = videoId,
                            addedDate = -1,
                            finished = true,
                            positionMillis = Long.MAX_VALUE,
                        ),
                    )
                }
                isWatched = true
            }
            VideoOption.MARK_UNWATCHED -> {
                withContext(io) { UserDataRepository.instance.removeFromWatchHistory(videoId) }
                isWatched = false
            }
        }
        return isWatched
    }
}

private class DesktopChannelActions(
    private val channel: ChannelRef,
    private val isSubscribed: Boolean,
    private val onAddToGroup: () -> Unit,
    private val notices: DesktopOutside,
) : ChannelActionsPort {
    override fun state() =
        ChannelOptionsState(
            isSubscribed = isSubscribed,
            isSeriesOnly = ChannelSettingSet.seriesOnlyFeedScope.isEnabled(channel.id),
            isAudioOnly = ChannelSettingSet.audioOnlyDefault.isEnabled(channel.id),
        )

    override suspend fun run(option: ChannelOption) {
        when (option) {
            ChannelOption.SHARE -> notices.copy("https://www.youtube.com/channel/${channel.id}")
            ChannelOption.PLAY_LATEST,
            ChannelOption.PLAY_ON_BACKGROUND -> notices.notify(PlaybackLater)
            ChannelOption.ADD_TO_GROUP -> onAddToGroup()
            ChannelOption.FEED_SCOPE -> {
                val seriesOnly = !state().isSeriesOnly
                ChannelSettingSet.seriesOnlyFeedScope.set(channel.id, seriesOnly)
                notices.notify(
                    if (seriesOnly) "Feed Scope: series only" else "Feed Scope: all uploads",
                )
            }
            ChannelOption.AUDIO_ONLY_DEFAULT -> {
                val audioOnly = !state().isAudioOnly
                ChannelSettingSet.audioOnlyDefault.set(channel.id, audioOnly)
                notices.notify(if (audioOnly) "Audio-only default on" else "Audio-only default off")
            }
        }
    }
}

private class DesktopPlaylistActions(
    private val playlist: PlaylistRef,
    private val notices: DesktopOutside,
    private val io: CoroutineDispatcher,
    private val onPlaylistDownload: (PlaylistRef) -> Unit,
) : PlaylistActionsPort {
    override suspend fun isFollowed(): Boolean? =
        withContext(io) {
            runCatching { SeriesRepository.instance.isFollowed(playlist.id) }.getOrNull()
        }

    override fun options(isFollowed: Boolean?): List<PlaylistOption> =
        playlistOptions(playlist.type, isFollowed, PlayingQueue.isNotEmpty())

    override suspend fun run(option: PlaylistOption) {
        when (option) {
            PlaylistOption.SHARE ->
                notices.copy("https://www.youtube.com/playlist?list=${playlist.id}")
            PlaylistOption.FOLLOW ->
                withContext(io) {
                    val remote = MediaServiceRepository.instance.getPlaylist(playlist.id)
                    SeriesRepository.instance.follow(remote.toSeries(playlist.id))
                }
            PlaylistOption.UNFOLLOW ->
                withContext(io) { SeriesRepository.instance.unfollow(playlist.id) }
            PlaylistOption.DOWNLOAD -> onPlaylistDownload(playlist)
            PlaylistOption.PLAY_ON_BACKGROUND,
            PlaylistOption.ADD_TO_QUEUE,
            PlaylistOption.CLONE,
            PlaylistOption.EXPORT,
            PlaylistOption.RENAME,
            PlaylistOption.CHANGE_DESCRIPTION,
            PlaylistOption.DELETE -> notices.notify(PlaybackLater)
        }
    }
}

internal fun isYoutubePlaylistId(id: String) =
    id.startsWith("PL") && id.length == YoutubePlaylistIdLength
