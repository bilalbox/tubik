package com.github.libretube.shared.ui.video

import com.github.libretube.api.obj.Comment
import com.github.libretube.api.obj.CommentsPage
import com.github.libretube.api.obj.StreamItem
import com.github.libretube.api.obj.Streams
import com.github.libretube.shared.ui.browse.BrowseFixture
import com.github.libretube.shared.ui.browse.video
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancel
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

internal fun comment(id: String, replies: String? = null) =
    Comment(
        author = "Author $id",
        commentId = id,
        commentText = "Text $id",
        commentedTime = "now",
        commentorUrl = "/channel/$id",
        repliesPage = replies,
        hearted = false,
        likeCount = 1,
        pinned = false,
        thumbnail = "",
        verified = false,
        replyCount = 2,
    )

internal fun streams(vararg related: StreamItem) =
    Streams(
        title = "Title",
        description = "Description",
        uploader = "Uploader",
        uploaderUrl = "/channel/UC_ALLOWED",
        thumbnailUrl = "",
        category = "Education",
        uploaderVerified = false,
        duration = 100,
        relatedStreams = related.toList(),
    )

@OptIn(ExperimentalCoroutinesApi::class)
class VideoControllersTest {
    private val fixture = BrowseFixture()
    private val scope = CoroutineScope(Job() + UnconfinedTestDispatcher())
    private val requests = mutableListOf<String>()
    private val pages = mutableMapOf<String, CommentsPage>()
    private var held: CompletableDeferred<Unit>? = null
    private val comments =
        CommentsController(scope, fixture.accessControl) { id, next ->
            requests += "$id $next"
            held?.await()
            checkNotNull(pages["$id $next"]) { "no page" }
        }
    private var isRelatedOn = true
    private val labels = mutableMapOf<String, String>()
    private val positions = mutableMapOf<String, Long>()
    private val labelRequests = mutableListOf<String>()
    private var downloadReads = 0
    private var heldDownloads: CompletableDeferred<Unit>? = null
    private val related =
        object : RelatedSource {
            override val isOn
                get() = isRelatedOn

            override suspend fun downloads(): List<StreamItem> {
                downloadReads++
                heldDownloads?.await()
                return listOf(video("current"), video("downloaded"))
            }

            override suspend fun position(videoId: String) = positions[videoId]

            override suspend fun label(videoId: String): String? {
                labelRequests += videoId
                return labels[videoId]
            }
        }
    private val details = VideoDetailsController(scope, fixture.accessControl, related)

    @After
    fun tearDown() {
        scope.cancel()
        fixture.close()
    }

    private fun allowlist(isOn: Boolean) {
        fixture.storage.allowlistEnabled = isOn
    }

    private fun ids() = comments.comments?.state?.comments?.map { it.commentId }

    private fun relatedIds() = details.state.related.map { it.id }

    private fun page(id: String, next: String?, following: String?, vararg comments: String) {
        pages["$id $next"] =
            CommentsPage(comments.map { comment(it, "replies $it") }, false, following, 7)
    }

    @Test
    fun `pages follow each other until the last one`() {
        page("v", null, "2", "a", "b")
        page("v", "2", null, "b", "c")
        comments.open("v")
        assertEquals(listOf("a", "b"), ids())
        assertEquals(7L, comments.comments?.state?.count)
        comments.comments?.loadMore()
        comments.comments?.loadMore()
        assertEquals(listOf("a", "b", "c"), ids())
        assertEquals(listOf("v null", "v 2"), requests)
    }

    @Test
    fun `a page that names itself as the next one is the last one`() {
        page("v", null, "2", "a")
        page("v", "2", "2", "b")
        comments.open("v")
        repeat(3) { comments.comments?.loadMore() }
        assertEquals(listOf("v null", "v 2"), requests)
    }

    @Test
    fun `a failed page can be tried again`() {
        comments.open("v")
        assertTrue(comments.comments!!.state.hasFailed)
        comments.comments?.loadMore()
        assertEquals(1, requests.size)
        page("v", null, null, "a")
        comments.comments?.retry()
        assertEquals(listOf("a"), ids())
        assertFalse(comments.comments!!.state.hasFailed)
    }

    @Test
    fun `disabled comments are none`() {
        pages["v null"] = CommentsPage(disabled = true, commentCount = -1)
        comments.open("v")
        assertEquals(0L, comments.comments?.state?.count)
        assertTrue(comments.comments!!.state.isComplete)
    }

    @Test
    fun `comments are kept for the same video only`() {
        page("v", null, null, "a")
        page("w", null, null, "b")
        comments.open("v")
        comments.open("v")
        assertEquals(1, requests.size)
        comments.open("w")
        assertEquals(listOf("b"), ids())
    }

    @Test
    fun `comments of the last video don't arrive at the next one`() {
        page("v", null, null, "a")
        page("w", null, null, "b")
        val slow = CompletableDeferred<Unit>()
        held = slow
        comments.open("v")
        val last = comments.comments!!
        held = null
        comments.open("w")
        slow.complete(Unit)
        assertEquals(emptyList<Comment>(), last.state.comments)
        assertEquals(listOf("b"), ids())
    }

    @Test
    fun `a thread starts with the comment that is replied to`() {
        page("v", null, null, "a")
        page("v", "replies a", "more", "r1")
        page("v", "more", null, "r2")
        comments.open("v")
        comments.openReplies(comments.comments!!.state.comments.single())
        comments.replies?.loadMore()
        assertEquals(
            listOf("a", "r1", "r2"),
            comments.replies?.state?.comments?.map { it.commentId },
        )
        assertEquals(listOf("v null", "v replies a", "v more"), requests)
        comments.closeReplies()
        assertNull(comments.repliedTo)
        assertEquals(listOf("a"), ids())
    }

    @Test
    fun `a comment without replies doesn't open`() {
        page("v", null, null, "a")
        comments.open("v")
        comments.openReplies(comment("a"))
        assertNull(comments.repliedTo)
    }

    @Test
    fun `nothing is requested while the Allowlist is on`() {
        allowlist(true)
        page("v", null, null, "a")
        comments.open("v")
        assertNull(comments.comments)
        assertEquals(emptyList<String>(), requests)
    }

    @Test
    fun `turning on the Allowlist removes comments and replies`() {
        page("v", null, null, "a")
        page("v", "replies a", null, "r")
        comments.open("v")
        comments.openReplies(comments.comments!!.state.comments.single())
        allowlist(true)
        comments.onShown()
        assertNull(comments.comments)
        assertNull(comments.replies)
        assertNull(comments.repliedTo)
    }

    @Test
    fun `comments that arrive after the Allowlist was turned on aren't shown`() {
        page("v", null, null, "a")
        val slow = CompletableDeferred<Unit>()
        held = slow
        comments.open("v")
        val pages = comments.comments!!
        allowlist(true)
        slow.complete(Unit)
        assertEquals(emptyList<Comment>(), pages.state.comments)
    }

    @Test
    fun `neither more comments nor replies are loaded once the Allowlist is on`() {
        page("v", null, "2", "a")
        comments.open("v")
        val pages = comments.comments!!
        allowlist(true)
        pages.loadMore()
        assertEquals(emptyList<Comment>(), pages.state.comments)
        comments.openReplies(comment("a", "replies a"))
        assertNull(comments.repliedTo)
        assertEquals(listOf("v null"), requests)
    }

    @Test
    fun `related videos are those with a title, each once and not the current one`() {
        positions["b"] = 5000
        val streams =
            streams(
                video("a"),
                video("b"),
                video("b"),
                video("current"),
                video("x").copy(title = ""),
            )
        details.show(VideoDetails("current", streams))
        assertEquals(listOf("a", "b"), relatedIds())
        assertEquals(listOf(null, 5000L), details.state.related.map { it.positionMillis })
    }

    @Test
    fun `downloads are related to each other while offline`() {
        details.show(VideoDetails("current", streams(video("a")), isOffline = true))
        assertEquals(listOf("downloaded"), relatedIds())
    }

    @Test
    fun `the Allowlist hides related videos and comments, also while offline`() {
        allowlist(true)
        details.show(VideoDetails("current", streams(video("a"))))
        assertEquals(emptyList<String>(), relatedIds())
        assertFalse(details.state.canComment)
        details.show(VideoDetails("current", streams(), isOffline = true))
        assertEquals(emptyList<String>(), relatedIds())
        assertEquals(0, downloadReads)
    }

    @Test
    fun `turning on the Allowlist hides what is shown`() {
        details.show(VideoDetails("current", streams(video("a"))))
        assertTrue(details.state.canComment)
        allowlist(true)
        details.onShown()
        assertEquals(emptyList<String>(), relatedIds())
        assertFalse(details.state.canComment)
        details.show(VideoDetails("current", streams(video("a"))))
        assertEquals(emptyList<String>(), relatedIds())
        allowlist(false)
        details.onShown()
        assertEquals(listOf("a"), relatedIds())
        assertTrue(details.state.canComment)
    }

    @Test
    fun `downloads that arrive after the Allowlist was turned on aren't shown`() {
        val slow = CompletableDeferred<Unit>()
        heldDownloads = slow
        details.show(VideoDetails("current", streams(), isOffline = true))
        allowlist(true)
        slow.complete(Unit)
        assertEquals(emptyList<String>(), relatedIds())
    }

    @Test
    fun `the setting hides related videos`() {
        details.show(VideoDetails("current", streams(video("a"))))
        isRelatedOn = false
        details.onShown()
        assertEquals(emptyList<String>(), relatedIds())
        details.show(VideoDetails("next", streams(video("a"))))
        assertEquals(emptyList<String>(), relatedIds())
    }

    @Test
    fun `labels are requested once and only for what is seen`() {
        labels["a"] = "sponsor"
        details.show(VideoDetails("current", streams(video("a"), video("b"))))
        assertEquals(emptyList<String>(), labelRequests)
        runTestBlocking { repeat(2) { details.loadLabel("a") } }
        details.onShown()
        assertEquals(listOf("sponsor", null), details.state.related.map { it.label })
        assertEquals(listOf("a"), labelRequests)
        allowlist(true)
        runTestBlocking { details.loadLabel("b") }
        assertEquals(listOf("a"), labelRequests)
    }

    @Test
    fun `nothing is shown while the next video is loaded`() {
        details.show(VideoDetails("current", streams(video("a"))))
        details.hide()
        assertNull(details.state.video)
        assertEquals(emptyList<String>(), relatedIds())
    }

    private fun runTestBlocking(action: suspend () -> Unit) =
        kotlinx.coroutines.runBlocking { action() }
}
