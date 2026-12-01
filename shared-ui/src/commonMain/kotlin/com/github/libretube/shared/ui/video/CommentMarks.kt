package com.github.libretube.shared.ui.video

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.github.libretube.api.obj.Comment
import com.github.libretube.shared.ui.resources.Res
import com.github.libretube.shared.ui.resources.comment_pinned
import com.github.libretube.shared.ui.resources.comment_verified
import com.github.libretube.shared.ui.resources.ic_comment
import com.github.libretube.shared.ui.resources.ic_hearted
import com.github.libretube.shared.ui.resources.ic_pinned
import com.github.libretube.shared.ui.resources.ic_thumb_up
import com.github.libretube.shared.ui.resources.ic_verified
import org.jetbrains.compose.resources.DrawableResource
import org.jetbrains.compose.resources.StringResource
import org.jetbrains.compose.resources.painterResource
import org.jetbrains.compose.resources.stringResource

/** Who wrote a comment and when. The uploader of the video is highlighted. */
@Composable
internal fun CommentAuthor(comment: Comment, host: VideoHost) {
    val colors = MaterialTheme.colorScheme
    Row(
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        val owner =
            if (comment.channelOwner) {
                Modifier.background(colors.primary, CircleShape).padding(horizontal = 8.dp)
            } else Modifier
        Text(
            comment.author,
            Modifier.weight(1f, fill = false).then(owner),
            color = if (comment.channelOwner) colors.onPrimary else colors.onSurface,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            style = MaterialTheme.typography.labelMedium,
        )
        Text(
            comment.commentedTimeMillis?.let(host.format::formatAge) ?: comment.commentedTime,
            color = colors.onSurfaceVariant,
            maxLines = 1,
            style = MaterialTheme.typography.labelMedium,
        )
        if (comment.verified) Mark(Res.drawable.ic_verified, Res.string.comment_verified)
        if (comment.pinned) Mark(Res.drawable.ic_pinned, Res.string.comment_pinned)
    }
}

@Composable
private fun Mark(icon: DrawableResource, label: StringResource) =
    Icon(painterResource(icon), stringResource(label), Modifier.size(16.dp))

@Composable
internal fun CommentMarks(comment: Comment, host: CommentsHost, showsReplies: Boolean) {
    Row(
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Count(Res.drawable.ic_thumb_up, host.video.format.formatCount(comment.likeCount))
        if (comment.hearted) {
            Icon(
                painterResource(Res.drawable.ic_hearted),
                contentDescription = null,
                modifier = Modifier.size(14.dp),
                tint = Color.Unspecified,
            )
        }
        val avatar = host.creatorAvatar()
        if (comment.creatorReplied && !avatar.isNullOrBlank()) {
            host.images?.Show(avatar, Modifier.size(16.dp).clip(CircleShape))
        }
        if (showsReplies && comment.repliesPage != null) {
            val count = comment.replyCount.takeIf { it > 0 }?.let(host.video.format::formatCount)
            Count(Res.drawable.ic_comment, count.orEmpty())
        }
    }
}

@Composable
private fun Count(icon: DrawableResource, count: String) {
    Row(
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(painterResource(icon), contentDescription = null, modifier = Modifier.size(16.dp))
        Text(count, style = MaterialTheme.typography.labelMedium)
    }
}
