package com.github.libretube.shared.ui.video

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.github.libretube.api.obj.Comment
import com.github.libretube.api.obj.CommentsPage
import com.github.libretube.shared.ui.library.attempt
import com.github.libretube.util.AccessControl
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

/** @property count of all comments, or null while that isn't known */
data class CommentsState(
    val comments: List<Comment> = emptyList(),
    val count: Long? = null,
    val isLoading: Boolean = false,
    val hasFailed: Boolean = false,
    val isComplete: Boolean = false,
)

/** Comments or replies, page by page. There are none while the Allowlist is on. */
class CommentPages(
    private val scope: CoroutineScope,
    private val accessControl: AccessControl,
    first: List<Comment> = emptyList(),
    private val load: suspend (next: String?) -> CommentsPage,
) {
    var state by mutableStateOf(CommentsState(first))
        private set

    private var next: String? = null
    private var job: Job? = null

    fun loadMore() {
        if (!accessControl.policy.canViewComments) return clear()
        if (state.isComplete || state.hasFailed || job?.isActive == true) return
        state = state.copy(isLoading = true)
        job = scope.launch {
            val page = attempt { load(next) }
            // the Allowlist may have been turned on while they were loading
            if (accessControl.policy.canViewComments) add(page) else clear()
        }
    }

    private fun add(page: CommentsPage?) {
        val added = page?.comments.orEmpty()
        val isFirst = state.count == null
        // a page that repeats itself mustn't make this go on forever
        val repeats = page != null && page.nextpage == next
        next = if (page == null) next else page.nextpage
        state =
            state.copy(
                comments = (state.comments + added).distinctBy { it.commentId },
                // negative if they are disabled
                count = if (isFirst) page?.commentCount?.coerceAtLeast(0) else state.count,
                isLoading = false,
                hasFailed = page == null,
                isComplete = page != null && (page.nextpage == null || repeats),
            )
    }

    fun retry() {
        state = state.copy(hasFailed = false)
        loadMore()
    }

    fun clear() {
        job?.cancel()
        state = CommentsState(isComplete = true)
    }
}

/** The comments of the video that is played, and the replies to one of them. */
class CommentsController(
    private val scope: CoroutineScope,
    private val accessControl: AccessControl,
    /** The next page, or the first one if there is none. */
    private val load: suspend (videoId: String, next: String?) -> CommentsPage,
) {
    var comments by mutableStateOf<CommentPages?>(null)
        private set

    var replies by mutableStateOf<CommentPages?>(null)
        private set

    /** Whose replies are shown. */
    var repliedTo by mutableStateOf<Comment?>(null)
        private set

    private var videoId: String? = null

    /** Loads the comments of a video, unless that was already done. */
    fun open(videoId: String) {
        if (!accessControl.policy.canViewComments) return reset()
        if (this.videoId != videoId) {
            reset()
            this.videoId = videoId
            comments = CommentPages(scope, accessControl) { next -> load(videoId, next) }
        }
        comments?.let { if (it.state.comments.isEmpty()) it.loadMore() }
    }

    fun openReplies(comment: Comment) {
        onShown()
        val videoId = videoId ?: return
        val first = comment.repliesPage ?: return
        closeReplies()
        repliedTo = comment
        // a thread starts with the comment itself
        replies =
            CommentPages(scope, accessControl, listOf(comment)) { next ->
                    load(videoId, next ?: first)
                }
                .also { it.loadMore() }
    }

    fun closeReplies() {
        replies?.clear()
        replies = null
        repliedTo = null
    }

    /** Call whenever the screen is shown again: the Allowlist may have been turned on. */
    fun onShown() {
        if (!accessControl.policy.canViewComments) reset()
    }

    /** Call when another video is played. */
    fun reset() {
        closeReplies()
        comments?.clear()
        comments = null
        videoId = null
    }
}
