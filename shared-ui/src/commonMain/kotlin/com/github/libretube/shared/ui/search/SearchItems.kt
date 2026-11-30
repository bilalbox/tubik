package com.github.libretube.shared.ui.search

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.github.libretube.api.obj.ContentItem
import com.github.libretube.api.obj.StreamItem
import com.github.libretube.shared.ui.browse.Avatar
import com.github.libretube.shared.ui.browse.MediaImages
import com.github.libretube.shared.ui.browse.MediaRow
import com.github.libretube.shared.ui.browse.MediaRowContent
import com.github.libretube.shared.ui.browse.videoBadge
import com.github.libretube.shared.ui.browse.watchedPart
import com.github.libretube.shared.ui.channel.SubscribeButton
import com.github.libretube.shared.ui.channel.SubscribeController
import com.github.libretube.shared.ui.resources.Res
import com.github.libretube.shared.ui.resources.subscriberAndVideoCounts
import com.github.libretube.shared.ui.resources.subscribers
import com.github.libretube.shared.ui.resources.videoCount
import org.jetbrains.compose.resources.stringResource

private const val LargeFontScale = 1.3f

@Composable
internal fun SearchItem(
    row: SearchRow,
    subscribe: SubscribeController,
    host: RowHost,
    images: MediaImages?,
    showsUploader: Boolean = true,
) {
    when (row.item.type) {
        StreamItem.TYPE_STREAM -> VideoItem(row, host, images, showsUploader)
        StreamItem.TYPE_CHANNEL -> ChannelItem(row, subscribe, host, images)
        StreamItem.TYPE_PLAYLIST -> PlaylistItem(row, host, images, showsUploader)
    }
}

@Composable
private fun VideoItem(
    row: SearchRow,
    host: RowHost,
    images: MediaImages?,
    showsUploader: Boolean,
) {
    val item = row.item
    MediaRow(
        MediaRowContent(
            title = item.title.orEmpty(),
            details =
                listOf(
                    host.details(item),
                    item.uploaderName.orEmpty().takeIf { showsUploader }.orEmpty(),
                ),
            thumbnailUrl = item.thumbnail,
            badge = videoBadge(item.toStreamItem()),
            progress = watchedPart(row.positionMillis, item.duration),
            isDownloaded = row.isDownloaded,
        ),
        images,
        { host.open(row) },
        { host.showOptions(row) },
        trailing = {
            val avatar = item.uploaderAvatar
            if (showsUploader && !avatar.isNullOrEmpty()) {
                Avatar(
                    avatar,
                    item.uploaderName.orEmpty(),
                    images,
                    { host.openChannel(item) },
                )
            }
        },
    )
}

@Composable
private fun PlaylistItem(
    row: SearchRow,
    host: RowHost,
    images: MediaImages?,
    showsUploader: Boolean,
) {
    val item = row.item
    MediaRow(
        MediaRowContent(
            title = item.name.orEmpty(),
            details = listOf(item.uploaderName.orEmpty().takeIf { showsUploader }.orEmpty()),
            thumbnailUrl = item.thumbnail,
            badge = item.videos.takeIf { it >= 0 }?.toString(),
        ),
        images,
        { host.open(row) },
        { host.showOptions(row) },
    )
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun ChannelItem(
    row: SearchRow,
    subscribe: SubscribeController,
    host: RowHost,
    images: MediaImages?,
) {
    val item = row.item
    val channel = item.toChannelInfo(row.id)
    // next to the button, large text would be too narrow for its words
    val isLargeText = LocalDensity.current.fontScale > LargeFontScale
    Row(
        Modifier.fillMaxWidth()
            .combinedClickable(
                onClick = { host.open(row) },
                onLongClick = { host.showOptions(row) },
            )
            .padding(horizontal = 16.dp, vertical = 6.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Avatar(
            item.thumbnail,
            item.name.orEmpty(),
            images,
            { host.open(row) },
            Modifier.size(56.dp),
        )
        Column(Modifier.weight(1f)) {
            Text(
                item.name.orEmpty(),
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                style = MaterialTheme.typography.titleSmall,
            )
            Text(
                channelDetails(item, host),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                style = MaterialTheme.typography.bodySmall,
            )
            if (isLargeText) SubscribeButton(channel, subscribe)
        }
        if (!isLargeText) SubscribeButton(channel, subscribe)
    }
}

@Composable
private fun channelDetails(item: ContentItem, host: RowHost): String {
    val subscribers = host.formatCount(item.subscribers)
    return when {
        item.subscribers >= 0 && item.videos >= 0 ->
            stringResource(
                Res.string.subscriberAndVideoCounts,
                subscribers,
                item.videos,
            )
        item.subscribers >= 0 -> stringResource(Res.string.subscribers, subscribers)
        item.videos >= 0 -> stringResource(Res.string.videoCount, item.videos)
        else -> ""
    }
}
