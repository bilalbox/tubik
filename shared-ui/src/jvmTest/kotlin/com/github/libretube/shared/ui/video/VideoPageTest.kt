package com.github.libretube.shared.ui.video

import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performSemanticsAction
import com.github.libretube.api.obj.CommentsPage
import com.github.libretube.api.obj.StreamItem
import com.github.libretube.shared.ui.browse.AllowedChannel
import com.github.libretube.shared.ui.browse.BrowseFixture
import com.github.libretube.shared.ui.browse.video
import com.github.libretube.shared.ui.channel.ChannelInfo
import com.github.libretube.shared.ui.channel.SubscribeController
import com.github.libretube.shared.ui.channel.SubscriptionStore
import com.github.libretube.shared.ui.pin.ParentPinController
import com.github.libretube.shared.ui.theme.TubikTheme
import java.util.Locale
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancel
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Before
import org.junit.Rule
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class VideoPageTest {
    @get:Rule val compose = createComposeRule()

    private val fixture = BrowseFixture()
    private val scope = CoroutineScope(Job() + UnconfinedTestDispatcher())
    private val events = mutableListOf<String>()
    private val pin = ParentPinController(fixture.accessControl)
    private val subscribed = mutableSetOf(AllowedChannel)
    private val store =
        object : SubscriptionStore {
            override suspend fun isSubscribed(channelId: String) = channelId in subscribed

            override suspend fun subscribe(channel: ChannelInfo) {
                subscribed += channel.id
            }

            override suspend fun unsubscribe(channelId: String) {
                subscribed -= channelId
            }
        }
    private val related =
        object : RelatedSource {
            override val isOn = true

            override suspend fun downloads() = emptyList<StreamItem>()

            override suspend fun position(videoId: String): Long? = null

            override suspend fun label(videoId: String): String? = null
        }
    private val format =
        object : VideoFormat {
            override fun formatCount(count: Long) = "$count short"

            override fun formatFullCount(count: Long) = "$count full"

            override fun formatAge(millis: Long) = "long ago"

            override fun formatDate(millis: Long) = "a date"

            override fun details(item: StreamItem) = "details ${item.url}"
        }
    private val host =
        object : VideoHost {
            override val format = this@VideoPageTest.format

            override fun openLink(url: String) = add("link $url")

            override fun openChannel(url: String?) = add("channel $url")

            override fun search(tag: String) = add("search $tag")

            override fun openVideo(item: StreamItem) = add("video ${item.url}")

            override fun showOptions(item: StreamItem) = add("options ${item.url}")

            override fun openComments() = add("comments")

            override fun copy(text: String) = add("copy $text")
        }
    private var isAudioOnly = false
    private val page =
        VideoPageHost(
            VideoDetailsController(scope, fixture.accessControl, related),
            SubscribeController(scope, fixture.accessControl, pin, store),
            host,
            VideoButtons(
                { add("share") },
                { add("download") },
                { add("save") },
                { add("audio") },
                null,
                { add("screenshot") },
                playVideo = { add("video") },
                isAudioOnly = { isAudioOnly },
            ),
            images = null,
        )
    private val details
        get() = page.controller

    @Before fun setUp() = Locale.setDefault(Locale.ENGLISH)

    @After
    fun tearDown() {
        scope.cancel()
        fixture.close()
    }

    private fun add(event: String) {
        events += event
    }

    private fun show(video: VideoDetails = VideoDetails("current", streams(video("a")))) {
        details.show(video)
        compose.setContent { TubikTheme(false) { VideoPage(page, showsRelated = true) } }
        compose.waitForIdle()
    }

    private fun click(text: String) =
        compose.onNodeWithText(text).performSemanticsAction(SemanticsActions.OnClick)

    private fun assertShown(text: String, isShown: Boolean) {
        val nodes = compose.onAllNodes(hasText(text)).fetchSemanticsNodes()
        assertEquals(text, isShown, nodes.isNotEmpty())
    }

    @Test
    fun `audio offers the way back to the video`() {
        isAudioOnly = true
        show()
        assertShown("Audio", false)
        click("Video")
        assertEquals(listOf("video"), events)
    }

    @Test
    fun `everything leads to where it should`() {
        show()
        listOf("Share", "Download", "Save", "Audio", "Screenshot", "Comments", "Uploader").forEach {
            click(it)
        }
        click("Title a")
        assertEquals(
            listOf(
                "share",
                "download",
                "save",
                "audio",
                "screenshot",
                "comments",
                "channel /channel/UC_ALLOWED",
                "video a",
            ),
            events,
        )
        assertShown("PiP", false)
    }

    @Test
    fun `the Allowlist hides comments, related videos and the subscribe button`() {
        fixture.storage.allowlistEnabled = true
        show()
        assertShown("Title", true)
        listOf("Comments", "Title a", "Subscribe", "Unsubscribe").forEach {
            assertShown(it, false)
        }
    }

    @Test
    fun `turning on the Allowlist hides them at once`() {
        show()
        assertShown("Comments", true)
        assertShown("Title a", true)
        fixture.storage.allowlistEnabled = true
        details.onShown()
        compose.waitForIdle()
        assertShown("Comments", false)
        assertShown("Title a", false)
    }

    @Test
    fun `unsubscribing needs the Parent PIN`() {
        fixture.accessControl.setPin("1234")
        show()
        click("Unsubscribe")
        assertNotNull(pin.state)
        assertEquals(setOf(AllowedChannel), subscribed)
        pin.submit("1234")
        assertEquals(emptySet<String>(), subscribed)
    }

    @Test
    fun `offline and live videos can't be downloaded`() {
        show(VideoDetails("current", streams(), isOffline = true))
        assertShown("Download", false)
        details.show(VideoDetails("live", streams().copy(livestream = true)))
        compose.waitForIdle()
        assertShown("Download", false)
        details.show(VideoDetails("video", streams()))
        compose.waitForIdle()
        assertShown("Download", true)
    }

    @Test
    fun `the description opens on a click and is closed for the next video`() {
        val streams = streams().copy(tags = listOf("tag"), views = 5, dislikes = -1)
        show(VideoDetails("current", streams))
        assertShown("Description", false)
        assertShown("5 short views", true)
        click("Title")
        assertShown("Description", true)
        assertShown("5 full views", true)
        click("tag")
        assertEquals(listOf("search tag"), events)
        details.show(VideoDetails("next", streams))
        compose.waitForIdle()
        assertShown("Description", false)
    }

    @Test
    fun `nothing is shown while a video is loaded`() {
        show()
        details.hide()
        compose.waitForIdle()
        listOf("Title", "Share", "Uploader", "Comments").forEach { assertShown(it, false) }
    }

    @Test
    fun `comments open their replies, channel and text`() {
        val controller =
            CommentsController(scope, fixture.accessControl) { _, next ->
                if (next == null)
                    CommentsPage(listOf(comment("a", "r"), comment("b")), commentCount = 2)
                else CommentsPage(listOf(comment("reply")))
            }
        controller.open("current")
        compose.setContent {
            TubikTheme(false) {
                CommentsContent(CommentsHost(controller, host, null, { null }, { add("close") }))
            }
        }
        compose.waitForIdle()
        assertShown("Comments (2 short)", true)
        val text = SemanticsMatcher("merged") { hasText("Text b").matches(it) }
        compose.onNode(text).performSemanticsAction(SemanticsActions.OnLongClick)
        compose.onNode(hasText("Text a")).performSemanticsAction(SemanticsActions.OnClick)
        compose.waitForIdle()
        assertShown("Replies (2 short)", true)
        assertShown("Text reply", true)
        assertShown("Text b", false)
        compose.onNodeWithContentDescription("Comments").performClick()
        compose.waitForIdle()
        assertShown("Text b", true)
        compose.onNodeWithContentDescription("Close").performClick()
        assertEquals(listOf("copy Text b", "close"), events)
    }
}
