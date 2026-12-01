// Previews are only called by the generated screenshot tests; detekt recognizes @Preview itself but
// not multi-preview annotations.
@file:Suppress("UnusedPrivateFunction")

package com.github.libretube.shared.ui.video

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import com.github.libretube.api.obj.Comment
import com.github.libretube.api.obj.CommentsPage
import com.github.libretube.api.obj.MetaInfo
import com.github.libretube.api.obj.StreamItem
import com.github.libretube.api.obj.Streams
import com.github.libretube.shared.ui.channel.ChannelInfo
import com.github.libretube.shared.ui.channel.SubscribeController
import com.github.libretube.shared.ui.channel.SubscriptionStore
import com.github.libretube.shared.ui.theme.PreviewScreens
import com.github.libretube.shared.ui.theme.TubikTheme
import com.github.libretube.util.AccessControl
import com.github.libretube.util.InMemoryAccessControlStorage
import com.github.libretube.util.PinPromptAdapter
import kotlin.time.Instant

private const val Duration = 640L
private const val HalfWatchedMillis = 320_000L
private const val Uploaded = 1_700_000_000_000L
private const val Views = 1234567L
private const val Likes = 4200L

private val PreviewStreams =
    Streams(
        title = "How rockets land, with a title that is longer than what fits into two lines here",
        description =
            "All about <b>landing</b>:<br><a href=\"https://youtu.be/x?t=83\">1:23</a> The engine",
        uploadTimestamp = Instant.fromEpochMilliseconds(Uploaded),
        uploaded = Uploaded,
        uploader = "Science Channel",
        uploaderUrl = "/channel/UC",
        uploaderAvatar = "avatar",
        thumbnailUrl = "",
        category = "Education",
        tags = listOf("space", "rockets", "engineering", "physics for everyone"),
        metaInfo =
            listOf(
                MetaInfo(
                    "Space",
                    "From an encyclopedia.",
                    listOf("https://a.example"),
                    listOf("Read"),
                ),
            ),
        uploaderVerified = true,
        duration = Duration,
        views = Views,
        likes = Likes,
        dislikes = -1,
        uploaderSubscriberCount = Views,
        relatedStreams =
            List(3) {
                StreamItem(
                    url = "/watch?v=video$it",
                    title = "Related video $it with a longer title",
                    uploaderName = "Another Channel",
                    uploaderAvatar = "avatar",
                    uploaderUrl = "/channel/UC$it",
                    duration = Duration,
                    uploaded = Uploaded,
                    views = Views,
                )
            },
    )

private object PreviewHost : VideoHost {
    override val format = PreviewFormat

    override fun openLink(url: String) = Unit

    override fun openChannel(url: String?) = Unit

    override fun search(tag: String) = Unit

    override fun openVideo(item: StreamItem) = Unit

    override fun showOptions(item: StreamItem) = Unit

    override fun openComments() = Unit

    override fun copy(text: String) = Unit
}

private object PreviewFormat : VideoFormat {
    override fun formatCount(count: Long) = if (count == Views) "1.2M" else count.toString()

    override fun formatFullCount(count: Long) = "1,234,567"

    override fun formatAge(millis: Long) = "2 days ago"

    override fun formatDate(millis: Long) = "Nov 14, 2023"

    override fun details(item: StreamItem) = "${item.uploaderName} • 1.2M views • 2 days ago"
}

private object PreviewSubscriptions : SubscriptionStore {
    override suspend fun isSubscribed(channelId: String) = false

    override suspend fun subscribe(channel: ChannelInfo) = Unit

    override suspend fun unsubscribe(channelId: String) = Unit
}

private object PreviewRelated : RelatedSource {
    override val isOn = true

    override suspend fun downloads() = emptyList<StreamItem>()

    override suspend fun position(videoId: String) =
        if (videoId == "video1") HalfWatchedMillis else null

    override suspend fun label(videoId: String) = if (videoId == "video0") "sponsor" else null
}

@Composable
private fun Screen(content: @Composable () -> Unit) {
    TubikTheme(isSystemInDarkTheme()) { Surface(Modifier.fillMaxSize()) { content() } }
}

@Composable
private fun rememberHost(allowlist: Boolean = false): VideoPageHost {
    val scope = rememberCoroutineScope()
    val host = remember {
        val access =
            AccessControl(
                InMemoryAccessControlStorage(allowlistEnabled = allowlist),
                { setOf("UC") },
            )
        val pin = PinPromptAdapter { onVerified, _ -> onVerified() }
        VideoPageHost(
            VideoDetailsController(scope, access, PreviewRelated),
            SubscribeController(scope, access, pin, PreviewSubscriptions),
            PreviewHost,
            VideoButtons({}, {}, {}, {}, {}, {}),
            images = null,
        )
    }
    DisposableEffect(host) {
        host.controller.setLabel("sponsor")
        host.controller.show(VideoDetails("id", PreviewStreams))
        onDispose {}
    }
    return host
}

@PreviewScreens
@Composable
private fun VideoPagePreview() = Screen { VideoPage(rememberHost(), showsRelated = true) }

@PreviewScreens
@Composable
private fun VideoPageAllowlistPreview() = Screen {
    VideoPage(rememberHost(allowlist = true), showsRelated = true)
}

@PreviewScreens
@Composable
private fun DescriptionPreview() = Screen {
    Description(VideoDetails("id", PreviewStreams), null, PreviewHost, startExpanded = true)
}

@PreviewScreens
@Composable
private fun RelatedColumnPreview() = Screen { RelatedColumn(rememberHost()) }

private fun comment(id: String, text: String) =
    Comment(
        author = "Viewer $id",
        commentId = id,
        commentText = text,
        commentedTime = "",
        commentedTimeMillis = Uploaded,
        commentorUrl = "/channel/$id",
        repliesPage = "page",
        hearted = false,
        likeCount = 12,
        pinned = false,
        thumbnail = "avatar",
        verified = false,
        replyCount = 3,
    )

private val PreviewComments =
    listOf(
        comment("1", "The part at <a href=\"https://youtu.be/id?t=83\">1:23</a> is great!")
            .copy(pinned = true, verified = true, hearted = true),
        comment("2", "Thanks for watching, everyone.<br>See you next week!")
            .copy(channelOwner = true, author = "Science Channel"),
        comment("3", "First").copy(repliesPage = null),
    )

@Composable
private fun Comments(showReplies: Boolean) {
    val scope = rememberCoroutineScope()
    val controller = remember {
        val access = AccessControl(InMemoryAccessControlStorage(), { emptySet() })
        CommentsController(scope, access) { _, next ->
            CommentsPage(
                if (next == null) PreviewComments else PreviewComments.drop(1),
                commentCount = 3,
            )
        }
    }
    DisposableEffect(controller) {
        controller.open("id")
        if (showReplies) controller.openReplies(PreviewComments.first())
        onDispose {}
    }
    CommentsContent(CommentsHost(controller, PreviewHost, null, { null }, {}))
}

@PreviewScreens @Composable private fun CommentsPreview() = Screen { Comments(showReplies = false) }

@PreviewScreens @Composable private fun RepliesPreview() = Screen { Comments(showReplies = true) }
