package com.github.libretube.desktop.player

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.toAwtImage
import com.github.libretube.api.MediaServiceRepository
import com.github.libretube.api.obj.ChapterSegment
import com.github.libretube.api.obj.Segment
import com.github.libretube.api.obj.StreamItem
import com.github.libretube.api.obj.Streams
import com.github.libretube.data.settings.SettingsStore
import com.github.libretube.desktop.DesktopVideoFormat
import com.github.libretube.desktop.youtubePlaylistId
import com.github.libretube.desktop.youtubeStartSeconds
import com.github.libretube.desktop.youtubeVideoId
import com.github.libretube.domain.DomainRuntime
import com.github.libretube.domain.SponsorBlock
import com.github.libretube.domain.settings.AppSettings
import com.github.libretube.extensions.toID
import com.github.libretube.repo.RoomWatchStateStore
import com.github.libretube.shared.ui.app.FeedSubscriptionStore
import com.github.libretube.shared.ui.app.Outside
import com.github.libretube.shared.ui.app.PlayRequest
import com.github.libretube.shared.ui.browse.MediaImages
import com.github.libretube.shared.ui.channel.SubscribeController
import com.github.libretube.shared.ui.pin.ParentPinController
import com.github.libretube.shared.ui.video.CommentsController
import com.github.libretube.shared.ui.video.CommentsHost
import com.github.libretube.shared.ui.video.RelatedSource
import com.github.libretube.shared.ui.video.VideoButtons
import com.github.libretube.shared.ui.video.VideoDetails
import com.github.libretube.shared.ui.video.VideoDetailsController
import com.github.libretube.shared.ui.video.VideoHost
import com.github.libretube.shared.ui.video.VideoPageHost
import com.github.libretube.util.AccessControl
import java.io.File
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter
import javax.imageio.ImageIO
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Navigation & action hooks from the desktop Watch screen back to the browse shell. */
class DesktopPlayerHooks(
    val onOpenChannel: (String?) -> Unit = {},
    val onOpenPlaylist: (String) -> Unit = {},
    val onSearchTag: (String) -> Unit = {},
    val onDownload: (String) -> Unit = {},
    val onSaveToPlaylist: (StreamItem) -> Unit = {},
)

/**
 * Holds the shared video details, comments, chapters, and subscribe state for [DesktopPlayerLayer].
 */
@Suppress("LongParameterList") // Ports for scope/settings/outside/images/hooks/accessControl/io.
internal class DesktopVideoSession(
    private val scope: CoroutineScope,
    settings: SettingsStore,
    private val outside: Outside,
    images: MediaImages?,
    private val hooks: DesktopPlayerHooks,
    accessControl: AccessControl,
    private val io: CoroutineDispatcher = Dispatchers.IO,
    private val onPlay: (PlayRequest) -> Unit,
    private val onSeek: (Long) -> Unit,
    private val onMinimize: () -> Unit,
    onEnterPip: () -> Unit,
    private val currentFrame: () -> ImageBitmap?,
    private val currentItemId: () -> String?,
    onOpenCommentsTab: () -> Unit,
    isAudioOnly: () -> Boolean,
    onPlayAs: (audioOnly: Boolean) -> Unit,
) {
    val pin = ParentPinController(accessControl)
    val subscribe = SubscribeController(scope, accessControl, pin, FeedSubscriptionStore)

    var chapters by mutableStateOf<List<ChapterSegment>>(emptyList())
        private set

    var relatedMenuTarget by mutableStateOf<StreamItem?>(null)

    private val related =
        object : RelatedSource {
            override val isOn: Boolean
                get() = AppSettings.RelatedVideos.read(settings)

            override suspend fun downloads(): List<StreamItem> =
                withContext(io) {
                    DomainRuntime.database().downloadDao().getAll().map {
                        it.download.toStreamItem()
                    }
                }

            override suspend fun position(videoId: String): Long? =
                withContext(io) { RoomWatchStateStore.position(videoId) }

            override suspend fun label(videoId: String): String? =
                withContext(io) {
                    runCatching {
                        MediaServiceRepository.instance
                            .getSegments(videoId, SponsorBlock.CATEGORIES)
                            .segments
                            .firstOrNull { it.actionType == Segment.TYPE_FULL }
                            ?.category
                    }
                        .getOrNull()
                }
        }

    val details = VideoDetailsController(scope, accessControl, related)

    val comments =
        CommentsController(scope, accessControl) { videoId, next ->
            val media = MediaServiceRepository.instance
            withContext(io) {
                if (next == null) media.getComments(videoId)
                else media.getCommentsNextPage(videoId, next)
            }
        }

    private val videoHost =
        object : VideoHost {
            override val format = DesktopVideoFormat()

            override fun openLink(url: String) = handleLink(url)

            override fun openChannel(url: String?) {
                if (url.isNullOrBlank()) return
                onMinimize()
                hooks.onOpenChannel(url)
            }

            override fun search(tag: String) {
                onMinimize()
                hooks.onSearchTag(tag)
            }

            override fun openVideo(item: StreamItem) {
                onPlay(
                    PlayRequest(
                        videoId = item.url.orEmpty().toID(),
                        ownerChannelId = item.uploaderUrl,
                    ),
                )
            }

            override fun showOptions(item: StreamItem) {
                relatedMenuTarget = item
            }

            override fun openComments() = onOpenCommentsTab()

            override fun copy(text: String) = outside.copy(text)
        }

    private val buttons =
        VideoButtons(
            share = {
                currentItemId()?.let { outside.copy("https://www.youtube.com/watch?v=$it") }
            },
            download = { currentItemId()?.let(hooks.onDownload) },
            save = {
                val video = details.state.video ?: return@VideoButtons
                hooks.onSaveToPlaylist(
                    StreamItem(
                        url = video.id,
                        title = video.streams.title,
                        uploaderName = video.streams.uploader,
                        uploaderUrl = video.streams.uploaderUrl,
                        duration = video.streams.duration,
                    ),
                )
            },
            playAudio = { onPlayAs(true) },
            playVideo = { onPlayAs(false) },
            isAudioOnly = isAudioOnly,
            enterPip = onEnterPip,
            takeScreenshot = ::saveScreenshot,
        )

    val pageHost = VideoPageHost(details, subscribe, videoHost, buttons, images)

    val commentsHost =
        CommentsHost(
            controller = comments,
            video = videoHost,
            images = images,
            creatorAvatar = { details.state.video?.streams?.uploaderAvatar },
            close = {},
        )

    fun onVideoResolved(videoId: String, streams: Streams?, isOffline: Boolean) {
        if (streams != null) {
            details.show(VideoDetails(videoId, streams, isOffline = isOffline))
            chapters = streams.chapters
            comments.open(videoId)
        } else {
            details.hide()
            chapters = emptyList()
            comments.reset()
        }
    }

    fun onSegmentsLoaded(segments: List<Segment>) {
        val whole = segments.filter { it.actionType == Segment.TYPE_FULL }
        details.setLabel(whole.firstNotNullOfOrNull { it.category })
    }

    fun onShown() {
        details.onShown()
        comments.onShown()
        subscribe.onShown()
    }

    fun clear() {
        details.hide()
        chapters = emptyList()
        comments.reset()
        relatedMenuTarget = null
    }

    private fun handleLink(url: String) {
        val linkedVideo = youtubeVideoId(url)
        val linkedPlaylist = if (linkedVideo == null) youtubePlaylistId(url) else null
        when {
            linkedVideo != null && linkedVideo == currentItemId() ->
                onSeek(youtubeStartSeconds(url) * MsPerSecond)
            linkedVideo != null ->
                onPlay(PlayRequest(linkedVideo, timestampSeconds = youtubeStartSeconds(url)))
            linkedPlaylist != null -> {
                onMinimize()
                hooks.onOpenPlaylist(linkedPlaylist)
            }
            else -> outside.openLink(url)
        }
    }

    private fun saveScreenshot() {
        val frame = currentFrame()
        if (frame == null) {
            outside.notify("No video frame available")
            return
        }
        scope.launch(io) {
            runCatching {
                val home = File(System.getProperty("user.home"))
                val pictures = home.resolve("Pictures").takeIf { it.isDirectory } ?: home
                val dir = pictures.resolve("Tubik").apply { mkdirs() }
                val stamp = LocalDateTime.now().format(ScreenshotTimeFormat)
                val out = dir.resolve("tubik-$stamp.png")
                ImageIO.write(frame.toAwtImage(), "png", out)
                out
            }
                .onSuccess { outside.notify("Saved screenshot: ${it.name}") }
                .onFailure { outside.notify(it.message ?: "Could not save screenshot") }
        }
    }

    private companion object {
        const val MsPerSecond = 1_000L
        val ScreenshotTimeFormat: DateTimeFormatter = DateTimeFormatter.ofPattern("yyyyMMdd-HHmmss")
    }
}
