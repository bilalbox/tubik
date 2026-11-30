package com.github.libretube.shared.ui.feed

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import com.github.libretube.shared.ui.browse.Avatar
import com.github.libretube.shared.ui.browse.MediaCard
import com.github.libretube.shared.ui.browse.MediaImages
import com.github.libretube.shared.ui.browse.MediaRow
import com.github.libretube.shared.ui.browse.MediaRowContent
import com.github.libretube.shared.ui.browse.Scrim
import com.github.libretube.shared.ui.browse.formatDuration
import com.github.libretube.shared.ui.browse.videoBadge
import com.github.libretube.shared.ui.browse.watchedPart
import com.github.libretube.shared.ui.resources.Res
import com.github.libretube.shared.ui.resources.category_exclusive_access
import com.github.libretube.shared.ui.resources.category_selfpromo
import com.github.libretube.shared.ui.resources.category_sponsor
import com.github.libretube.shared.ui.resources.episode_listen
import com.github.libretube.shared.ui.resources.ic_exclusive_content
import com.github.libretube.shared.ui.resources.ic_paid_content
import com.github.libretube.shared.ui.resources.ic_play
import com.github.libretube.shared.ui.resources.ic_selfpromo_content
import org.jetbrains.compose.resources.painterResource
import org.jetbrains.compose.resources.stringResource

@Composable
internal fun FeedCard(row: FeedRow, host: FeedHost, images: MediaImages?) {
    val item = row.item
    // ends when the card is scrolled away, and only ever belongs to this video
    val label by
        produceState<VideoLabelKind?>(null, row.videoId) {
            value = host.label(row.videoId)
        }
    MediaCard(
        MediaRowContent(
            title = item.title.orEmpty(),
            details = listOf(host.details(item)),
            thumbnailUrl = item.thumbnail,
            badge = videoBadge(item),
            progress = watchedPart(row.positionMillis, item.duration),
        ),
        images,
        { host.open(item) },
        { host.showOptions(item) },
        leading = {
            item.uploaderAvatar?.let { avatar ->
                Avatar(
                    avatar,
                    item.uploaderName.orEmpty(),
                    images,
                    { host.openChannel(item) },
                )
            }
        },
        overlay = { label?.let { LabelBadge(it) } },
    )
}

@Composable
private fun LabelBadge(label: VideoLabelKind) {
    val (text, icon) =
        when (label) {
            VideoLabelKind.SPONSOR -> Res.string.category_sponsor to Res.drawable.ic_paid_content
            VideoLabelKind.SELF_PROMOTION ->
                Res.string.category_selfpromo to Res.drawable.ic_selfpromo_content
            VideoLabelKind.EXCLUSIVE_ACCESS ->
                Res.string.category_exclusive_access to Res.drawable.ic_exclusive_content
        }
    Icon(
        painterResource(icon),
        stringResource(text),
        Modifier.padding(4.dp).background(Scrim, CircleShape).padding(6.dp).size(16.dp),
        tint = Color.White,
    )
}

/** An audio-style row: tapping opens the episode, the button always listens to it. */
@Composable
internal fun EpisodeRow(row: FeedRow, host: FeedHost, images: MediaImages?) {
    val item = row.item
    val duration = item.duration?.takeIf { it > 0 }?.let(::formatDuration)
    MediaRow(
        MediaRowContent(
            title = item.title.orEmpty(),
            details =
                listOf(
                    listOfNotNull(item.seriesName ?: item.uploaderName, duration)
                        .joinToString(" · "),
                ),
            thumbnailUrl = item.thumbnail,
            progress = watchedPart(row.positionMillis, item.duration),
        ),
        images,
        { host.open(item) },
        { host.showOptions(item) },
        trailing = {
            FilledTonalIconButton({ host.listen(item) }) {
                Icon(
                    painterResource(Res.drawable.ic_play),
                    stringResource(Res.string.episode_listen),
                )
            }
        },
    )
}
