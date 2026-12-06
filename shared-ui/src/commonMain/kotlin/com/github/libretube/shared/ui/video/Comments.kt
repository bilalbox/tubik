package com.github.libretube.shared.ui.video

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.github.libretube.api.obj.Comment
import com.github.libretube.shared.ui.browse.Avatar
import com.github.libretube.shared.ui.browse.MediaImages
import com.github.libretube.shared.ui.resources.Res
import com.github.libretube.shared.ui.resources.comments
import com.github.libretube.shared.ui.resources.comments_count
import com.github.libretube.shared.ui.resources.ic_arrow_back
import com.github.libretube.shared.ui.resources.ic_arrow_downward
import com.github.libretube.shared.ui.resources.ic_close
import com.github.libretube.shared.ui.resources.no_comments_available
import com.github.libretube.shared.ui.resources.replies
import com.github.libretube.shared.ui.resources.retry
import com.github.libretube.shared.ui.resources.tooltip_close
import com.github.libretube.shared.ui.resources.tooltip_scroll_to_top
import com.github.libretube.shared.ui.resources.unknown_error
import kotlinx.coroutines.launch
import org.jetbrains.compose.resources.painterResource
import org.jetbrains.compose.resources.stringResource

private const val PrefetchDistance = 5
private const val UpsideDown = 180f

/** @property creatorAvatar shown on comments that the uploader of the video replied to */
class CommentsHost(
    val controller: CommentsController,
    val video: VideoHost,
    val images: MediaImages?,
    val creatorAvatar: () -> String?,
    val close: () -> Unit,
)

/** The comments of a video, or the replies to one of them. */
@Composable
fun CommentsContent(
    host: CommentsHost,
    modifier: Modifier = Modifier,
    showCloseButton: Boolean = true,
) {
    val controller = host.controller
    val listState = rememberLazyListState()
    val repliesState = key(controller.repliedTo?.commentId) { rememberLazyListState() }
    val areReplies = controller.repliedTo != null
    val shownState = if (areReplies) repliesState else listState
    Column(modifier.fillMaxWidth()) {
        Header(host, shownState, showCloseButton)
        HorizontalDivider()
        val pages = (if (areReplies) controller.replies else controller.comments) ?: return
        CommentList(pages, host, shownState, areReplies)
    }
}

@Composable
private fun Header(
    host: CommentsHost,
    listState: LazyListState,
    showCloseButton: Boolean,
) {
    val controller = host.controller
    val scope = rememberCoroutineScope()
    val isScrolled by remember(listState) { derivedStateOf { listState.firstVisibleItemIndex > 0 } }
    Row(
        Modifier.fillMaxWidth().padding(horizontal = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (controller.repliedTo != null) {
            IconButton(controller::closeReplies) {
                Icon(
                    painterResource(Res.drawable.ic_arrow_back),
                    stringResource(Res.string.comments),
                )
            }
        }
        Text(
            title(host),
            Modifier.weight(1f).padding(horizontal = 8.dp),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            style = MaterialTheme.typography.titleMedium,
        )
        if (isScrolled) {
            IconButton({ scope.launch { listState.animateScrollToItem(0) } }) {
                Icon(
                    painterResource(Res.drawable.ic_arrow_downward),
                    stringResource(Res.string.tooltip_scroll_to_top),
                    Modifier.rotate(UpsideDown),
                )
            }
        }
        if (showCloseButton) {
            IconButton(host.close) {
                Icon(
                    painterResource(Res.drawable.ic_close),
                    stringResource(Res.string.tooltip_close),
                )
            }
        }
    }
}

@Composable
private fun title(host: CommentsHost): String {
    val repliedTo = host.controller.repliedTo
    val count = host.controller.comments?.state?.count
    return when {
        repliedTo != null ->
            "${stringResource(Res.string.replies)} (${host.video.format.formatCount(repliedTo.replyCount)})"
        count != null ->
            stringResource(Res.string.comments_count, host.video.format.formatCount(count))
        else -> stringResource(Res.string.comments)
    }
}

@Composable
private fun CommentList(
    pages: CommentPages,
    host: CommentsHost,
    listState: LazyListState,
    areReplies: Boolean,
) {
    val state = pages.state
    OnListNearEnd(listState, pages)
    LazyColumn(Modifier.fillMaxWidth(), listState) {
        itemsIndexed(
            state.comments,
            key = { _, comment -> comment.commentId },
            contentType = { _, _ -> "comment" },
        ) { index, comment ->
            val isReply = areReplies && index > 0
            CommentItem(comment, host, areReplies, isReply)
        }
        item(key = "status", contentType = "status") { Status(state, pages::retry) }
    }
}

/** Loads more while the end of the list is visible or close. */
@Composable
private fun OnListNearEnd(listState: LazyListState, pages: CommentPages) {
    val current by rememberUpdatedState(pages)
    LaunchedEffect(listState) {
        snapshotFlow {
            val info = listState.layoutInfo
            val last = info.visibleItemsInfo.lastOrNull()?.index ?: 0
            (last + PrefetchDistance >= info.totalItemsCount) to current.state
        }
            .collect { (isNearEnd, _) -> if (isNearEnd) current.loadMore() }
    }
}

@Composable
private fun Status(state: CommentsState, onRetry: () -> Unit) {
    Box(Modifier.fillMaxWidth().padding(16.dp), Alignment.Center) {
        when {
            state.isLoading -> CircularProgressIndicator()
            state.hasFailed ->
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(stringResource(Res.string.unknown_error))
                    TextButton(onRetry) { Text(stringResource(Res.string.retry)) }
                }
            state.isComplete && state.comments.isEmpty() ->
                Text(stringResource(Res.string.no_comments_available))
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun CommentItem(
    comment: Comment,
    host: CommentsHost,
    areReplies: Boolean,
    isReply: Boolean,
) {
    val links = rememberLinks(host.video::openLink)
    val text =
        remember(comment.commentText, links) { htmlText(comment.commentText.orEmpty(), links) }
    val background =
        if (areReplies && !isReply) MaterialTheme.colorScheme.surfaceContainerHighest
        else MaterialTheme.colorScheme.surface.copy(alpha = 0f)
    Row(
        Modifier.fillMaxWidth()
            .background(background)
            .combinedClickable(
                onClick = { if (!areReplies) host.controller.openReplies(comment) },
                onLongClick = { host.video.copy(text.text) },
            )
            .padding(start = if (isReply) 40.dp else 16.dp, end = 16.dp)
            .padding(vertical = 12.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Avatar(
            comment.thumbnail,
            comment.author,
            host.images,
            {
                host.close()
                host.video.openChannel(comment.commentorUrl)
            },
            Modifier.size(28.dp),
        )
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            CommentAuthor(comment, host.video)
            Text(text, style = MaterialTheme.typography.bodyMedium)
            CommentMarks(comment, host, showsReplies = !areReplies)
        }
    }
}
