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
import com.github.libretube.shared.ui.playlist.PlaylistDialog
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
private const val PlaylistsLater = "Playlists aren't available here"
private val HtmlTag = Regex("<[^>]+>")
private const val Billion = 1_000_000_000.0
private const val Million = 1_000_000.0
private const val Thousand = 1_000.0
private const val DaysPerYear = 365
private const val DaysPerMonth = 30
private const val DaysPerWeek = 7
private const val YoutubePlaylistIdLength = 34

/** The shared screens on desktop; Screen Pin is absent (ADR-0006). */
@Suppress("LongParameterList") // Notices/io/play/download/playlist ports are independent.
class DesktopTubikPlatform(
    private val settingsStore: SettingsStore,
    val notices: DesktopOutside,
    io: CoroutineDispatcher = Dispatchers.IO,
    private val onPlay: (PlayRequest) -> Unit = { notices.notify(PlaybackLater) },
    onDownload: (String) -> Unit = { notices.notify(PlaybackLater) },
    onPlaylistDownload: (PlaylistRef) -> Unit = { notices.notify(PlaybackLater) },
    playlistDialogs: DesktopPlaylistDialogs? = null,
) : TubikPlatform {
    override val settings: SettingsStore
        get() = settingsStore

    override val format = DesktopVideoFormat()
    override val actions =
        DesktopItemActions(notices, io, onPlay, onDownload, onPlaylistDownload, playlistDialogs)
    override val text = DesktopText()
    override val outside: Outside
        get() = notices

    override val showsDownloadsTab = true

    override fun play(request: PlayRequest) = onPlay(request)

    override suspend fun videoLabel(videoId: String): VideoLabelKind? = null
}

class DesktopOutside(
    private val onNotice: (String) -> Unit,
    private val authorizeExternal: (action: () -> Unit) -> Unit = { it() },
    private val browse: (URI) -> Unit = { Desktop.getDesktop().browse(it) },
    private val writeClipboard: (String) -> Unit = { text ->
        Toolkit.getDefaultToolkit().systemClipboard.setContents(StringSelection(text), null)
    },
) : Outside {
    constructor(
        onNotice: (String) -> Unit,
    ) : this(onNotice = onNotice, authorizeExternal = { it() })

    override fun copy(text: String) {
        authorizeExternal {
            runCatching { writeClipboard(text) }
                .onSuccess { onNotice("Copied") }
                .onFailure { onNotice(it.message ?: "Could not copy") }
        }
    }

    override fun openLink(url: String) {
        val uri = parseSafeWebUri(url)
        if (uri == null) {
            onNotice(BLOCKED_UNSAFE_LINK)
            return
        }
        authorizeExternal {
            runCatching { browse(uri) }.onFailure { onNotice(it.message ?: "Could not open link") }
        }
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

    companion object {
        internal const val BLOCKED_UNSAFE_LINK = "Blocked unsafe link"
        private val AllowedSchemes = setOf("http", "https")

        internal fun parseSafeWebUri(url: String): URI? {
            val uri = runCatching { URI(url.trim()) }.getOrNull() ?: return null
            val scheme = uri.scheme?.lowercase(Locale.ROOT)
            return uri.takeIf { scheme in AllowedSchemes && !it.host.isNullOrBlank() }
        }
    }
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

    override fun plainText(html: String) = decodeHtmlEntities(html.replace(HtmlTag, "")).trim()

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

internal fun youtubePlaylistId(text: String): String? {
    val uri = runCatching { URI(text) }.getOrNull()
    val host = uri?.host
    val isYoutube =
        host != null &&
            (host.endsWith("youtu.be") ||
                host.contains("youtube.com") ||
                host.contains("piped.video"))
    return if (isYoutube) queryParam(uri, "list")?.takeIf { it.isNotBlank() } else null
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
            days >= DaysPerYear -> pluralAge(days / DaysPerYear, "year")
            days >= DaysPerMonth -> pluralAge(days / DaysPerMonth, "month")
            days >= DaysPerWeek -> pluralAge(days / DaysPerWeek, "week")
            days >= 1 -> pluralAge(days, "day")
            hours >= 1 -> pluralAge(hours, "hour")
            minutes >= 1 -> pluralAge(minutes, "minute")
            else -> "just now"
        }
    }

    override fun formatDate(millis: Long): String =
        Instant.ofEpochMilli(millis).atZone(ZoneId.systemDefault()).toLocalDate().format(date)

    override fun details(item: StreamItem) =
        DesktopText(this).viewsAndAge(item.views ?: -1, item.uploaded, item.uploaderName)
}

@Suppress("LongParameterList") // Notices/io/play/download/playlist-download are independent ports.
class DesktopItemActions(
    private val notices: DesktopOutside,
    private val io: CoroutineDispatcher,
    private val onPlay: (PlayRequest) -> Unit = { notices.notify(PlaybackLater) },
    private val onDownload: (String) -> Unit = { notices.notify(PlaybackLater) },
    private val onPlaylistDownload: (PlaylistRef) -> Unit = { notices.notify(PlaybackLater) },
    private val playlistDialogs: DesktopPlaylistDialogs? = null,
) : ItemActions {
    private val showPlaylistDialog: (PlaylistDialog) -> Unit = { dialog ->
        playlistDialogs?.show(dialog) ?: notices.notify(PlaylistsLater)
    }

    override fun video(item: StreamItem, playlistId: String?): VideoActionsPort =
        DesktopVideoActions(item, playlistId, notices, io, onPlay, onDownload, showPlaylistDialog)

    override fun channel(
        channel: ChannelRef,
        isSubscribed: Boolean,
        onAddToGroup: () -> Unit,
    ): ChannelActionsPort =
        DesktopChannelActions(channel, isSubscribed, onAddToGroup, notices, io, onPlay)

    override fun playlist(playlist: PlaylistRef): PlaylistActionsPort =
        DesktopPlaylistActions(
            playlist,
            notices,
            io,
            onPlay,
            onPlaylistDownload,
            showPlaylistDialog,
            onClone = { id -> playlistDialogs?.clone(id) ?: notices.notify(PlaylistsLater) },
        )

    override fun createPlaylist() = showPlaylistDialog(PlaylistDialog.Create())
}

@Suppress("LongParameterList") // Item/playlistId/notices/io/play/download stay discrete ports.
private class DesktopVideoActions(
    private val item: StreamItem,
    private val playlistId: String?,
    private val notices: DesktopOutside,
    private val io: CoroutineDispatcher,
    private val onPlay: (PlayRequest) -> Unit,
    private val onDownload: (String) -> Unit,
    private val showPlaylistDialog: (PlaylistDialog) -> Unit,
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
            VideoOption.PLAY_ON_BACKGROUND ->
                onPlay(
                    PlayRequest(
                        videoId = videoId,
                        ownerChannelId = item.uploaderUrl,
                        playlistId = playlistId,
                        audioOnly = true,
                    ),
                )
            VideoOption.ADD_TO_PLAYLIST -> showPlaylistDialog(PlaylistDialog.AddTo(item))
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

@Suppress("LongParameterList") // Channel/subscription/group/notices/io/play are independent ports.
private class DesktopChannelActions(
    private val channel: ChannelRef,
    private val isSubscribed: Boolean,
    private val onAddToGroup: () -> Unit,
    private val notices: DesktopOutside,
    private val io: CoroutineDispatcher,
    private val onPlay: (PlayRequest) -> Unit,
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
            ChannelOption.PLAY_LATEST -> playLatest(audioOnly = false)
            ChannelOption.PLAY_ON_BACKGROUND -> playLatest(audioOnly = true)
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

    private suspend fun playLatest(audioOnly: Boolean) {
        val latest =
            withContext(io) {
                runCatching { MediaServiceRepository.instance.getChannel(channel.id) }
                    .getOrNull()
                    ?.relatedStreams
                    ?.firstOrNull()
            }
        val videoId = latest?.url?.toID()
        if (videoId.isNullOrBlank()) {
            notices.notify("No uploads to play")
            return
        }
        onPlay(
            PlayRequest(
                videoId = videoId,
                ownerChannelId = channel.id,
                audioOnly = audioOnly,
            ),
        )
    }
}

@Suppress("LongParameterList") // Playlist/notices/io/play/download/queue ports stay discrete.
private class DesktopPlaylistActions(
    private val playlist: PlaylistRef,
    private val notices: DesktopOutside,
    private val io: CoroutineDispatcher,
    private val onPlay: (PlayRequest) -> Unit,
    private val onPlaylistDownload: (PlaylistRef) -> Unit,
    private val showPlaylistDialog: (PlaylistDialog) -> Unit,
    private val onClone: (String) -> Unit,
    private val queueEnqueue: DesktopPlaylistQueueEnqueue = DesktopPlaylistQueueEnqueue(),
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
            PlaylistOption.ADD_TO_QUEUE ->
                withContext(io) {
                    runCatching { queueEnqueue.enqueueNow(playlist) }
                        .onFailure { error ->
                            notices.notify(error.localizedMessage ?: "Could not add playlist")
                        }
                }
            PlaylistOption.PLAY_ON_BACKGROUND -> playOnBackground()
            PlaylistOption.CLONE -> onClone(playlist.id)
            PlaylistOption.EXPORT ->
                showPlaylistDialog(PlaylistDialog.Export(playlist.id, playlist.name))
            PlaylistOption.RENAME ->
                showPlaylistDialog(PlaylistDialog.Rename(playlist.id, playlist.name))
            PlaylistOption.CHANGE_DESCRIPTION ->
                showPlaylistDialog(PlaylistDialog.Describe(playlist.id, playlist.description))
            PlaylistOption.DELETE -> showPlaylistDialog(PlaylistDialog.Delete(playlist.id))
        }
    }

    private suspend fun playOnBackground() {
        val first =
            withContext(io) {
                runCatching { queueEnqueue.enqueueNow(playlist) }
                    .onFailure { error ->
                        notices.notify(error.localizedMessage ?: "Could not play playlist")
                    }
                    .getOrNull()
            }
        val videoId = first?.url?.toID()
        if (videoId.isNullOrBlank()) {
            notices.notify("Playlist has no videos")
            return
        }
        onPlay(
            PlayRequest(
                videoId = videoId,
                ownerChannelId = first.uploaderUrl,
                playlistId = playlist.id,
                keepQueue = true,
                audioOnly = true,
            ),
        )
    }
}

internal fun isYoutubePlaylistId(id: String) =
    id.startsWith("PL") && id.length == YoutubePlaylistIdLength

private fun pluralAge(count: Long, unit: String): String =
    if (count == 1L) "1 $unit ago" else "$count ${unit}s ago"

private fun decodeHtmlEntities(text: String): String =
    text
        .replace("&amp;", "&")
        .replace("&lt;", "<")
        .replace("&gt;", ">")
        .replace("&quot;", "\"")
        .replace("&#39;", "'")
        .replace("&apos;", "'")
        .replace("&nbsp;", " ")
