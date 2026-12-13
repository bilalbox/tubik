package com.github.libretube.desktop

import com.github.libretube.api.obj.StreamItem
import com.github.libretube.data.settings.SettingsStore
import com.github.libretube.extensions.toID
import com.github.libretube.shared.ui.app.ChannelActionCallbacks
import com.github.libretube.shared.ui.app.ChannelActionsPort
import com.github.libretube.shared.ui.app.ChannelRef
import com.github.libretube.shared.ui.app.DefaultChannelActions
import com.github.libretube.shared.ui.app.DefaultPlaylistActions
import com.github.libretube.shared.ui.app.DefaultVideoActions
import com.github.libretube.shared.ui.app.ItemActions
import com.github.libretube.shared.ui.app.Notice
import com.github.libretube.shared.ui.app.Outside
import com.github.libretube.shared.ui.app.PlatformText
import com.github.libretube.shared.ui.app.PlayRequest
import com.github.libretube.shared.ui.app.PlaylistActionCallbacks
import com.github.libretube.shared.ui.app.PlaylistActionsPort
import com.github.libretube.shared.ui.app.PlaylistRef
import com.github.libretube.shared.ui.app.TubikPlatform
import com.github.libretube.shared.ui.app.VideoActionCallbacks
import com.github.libretube.shared.ui.app.VideoActionsPort
import com.github.libretube.shared.ui.app.VideoWatchPolicy
import com.github.libretube.shared.ui.feed.VideoLabelKind
import com.github.libretube.shared.ui.playlist.PlaylistDialog
import com.github.libretube.shared.ui.video.VideoFormat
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
        DesktopItemActions(
            settings = settingsStore,
            notices = notices,
            io = io,
            onPlay = onPlay,
            onDownload = onDownload,
            onPlaylistDownload = onPlaylistDownload,
            playlistDialogs = playlistDialogs,
        )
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

@Suppress("LongParameterList") // Settings/notices/io/play/download/playlist-download stay discrete.
class DesktopItemActions(
    private val settings: SettingsStore,
    private val notices: DesktopOutside,
    private val io: CoroutineDispatcher,
    private val onPlay: (PlayRequest) -> Unit = { notices.notify(PlaybackLater) },
    private val onDownload: (String) -> Unit = { notices.notify(PlaybackLater) },
    private val onPlaylistDownload: (PlaylistRef) -> Unit = { notices.notify(PlaybackLater) },
    private val playlistDialogs: DesktopPlaylistDialogs? = null,
    private val queueEnqueue: DesktopPlaylistQueueEnqueue = DesktopPlaylistQueueEnqueue(),
) : ItemActions {
    private val showPlaylistDialog: (PlaylistDialog) -> Unit = { dialog ->
        playlistDialogs?.show(dialog) ?: notices.notify(PlaylistsLater)
    }

    override fun video(item: StreamItem, playlistId: String?): VideoActionsPort =
        DefaultVideoActions(
            item = item,
            playlistId = playlistId,
            watchPolicy = VideoWatchPolicy.fromSettings(settings),
            io = io,
            callbacks =
                VideoActionCallbacks(
                    onPlayBackground = { videoId, plId ->
                        onPlay(
                            PlayRequest(
                                videoId = videoId,
                                ownerChannelId = item.uploaderUrl,
                                playlistId = plId,
                                audioOnly = true,
                            ),
                        )
                    },
                    onAddToPlaylist = { showPlaylistDialog(PlaylistDialog.AddTo(it)) },
                    onDownload = onDownload,
                    onShare = { videoId, _, _ ->
                        notices.copy("https://www.youtube.com/watch?v=$videoId")
                    },
                ),
        )

    override fun channel(
        channel: ChannelRef,
        isSubscribed: Boolean,
        onAddToGroup: () -> Unit,
    ): ChannelActionsPort =
        DefaultChannelActions(
            channel = channel,
            isSubscribed = isSubscribed,
            io = io,
            callbacks =
                ChannelActionCallbacks(
                    onShare = { ref ->
                        notices.copy("https://www.youtube.com/channel/${ref.id}")
                    },
                    onPlayLatest = { videoId, channelId, audioOnly ->
                        onPlay(
                            PlayRequest(
                                videoId = videoId,
                                ownerChannelId = channelId,
                                audioOnly = audioOnly,
                            ),
                        )
                    },
                    onAddToGroup = onAddToGroup,
                    onFeedScopeChanged = { seriesOnly ->
                        notices.notify(
                            if (seriesOnly) "Feed Scope: series only"
                            else "Feed Scope: all uploads",
                        )
                    },
                    onAudioOnlyChanged = { audioOnly ->
                        notices.notify(
                            if (audioOnly) "Audio-only default on" else "Audio-only default off",
                        )
                    },
                    onNoUploads = { notices.notify("No uploads to play") },
                ),
        )

    override fun playlist(playlist: PlaylistRef): PlaylistActionsPort =
        DefaultPlaylistActions(
            playlist = playlist,
            io = io,
            callbacks =
                PlaylistActionCallbacks(
                    onPlayBackground = ::playPlaylistOnBackground,
                    onAddToQueue = { ref ->
                        withContext(io) {
                            runCatching { queueEnqueue.enqueueNow(ref) }
                                .onFailure { error ->
                                    notices.notify(
                                        error.localizedMessage ?: "Could not add playlist",
                                    )
                                }
                        }
                    },
                    onClone = { id ->
                        playlistDialogs?.clone(id) ?: notices.notify(PlaylistsLater)
                    },
                    onShare = { ref ->
                        notices.copy("https://www.youtube.com/playlist?list=${ref.id}")
                    },
                    onDownload = onPlaylistDownload,
                    onPlaylistDialog = showPlaylistDialog,
                ),
        )

    override fun createPlaylist() = showPlaylistDialog(PlaylistDialog.Create())

    private suspend fun playPlaylistOnBackground(playlist: PlaylistRef) {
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
