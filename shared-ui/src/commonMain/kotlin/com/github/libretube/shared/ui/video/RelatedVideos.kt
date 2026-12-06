package com.github.libretube.shared.ui.video

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import com.github.libretube.shared.ui.browse.Avatar
import com.github.libretube.shared.ui.browse.MediaCard
import com.github.libretube.shared.ui.browse.MediaRow
import com.github.libretube.shared.ui.browse.MediaRowContent
import com.github.libretube.shared.ui.browse.Scrim
import com.github.libretube.shared.ui.browse.videoBadge
import com.github.libretube.shared.ui.browse.watchedPart
import com.github.libretube.shared.ui.theme.TubikSpacing
import org.jetbrains.compose.resources.painterResource
import org.jetbrains.compose.resources.stringResource

private val CardWidth = 250.dp

@Composable
internal fun RelatedRow(host: VideoPageHost, modifier: Modifier = Modifier) {
    val related = host.controller.state.related
    if (related.isEmpty()) return
    LazyRow(modifier.fillMaxWidth(), contentPadding = PaddingValues(vertical = 8.dp)) {
        items(related, key = { it.id }, contentType = { "related" }) {
            RelatedCard(it, host, Modifier.width(CardWidth))
        }
    }
}

/** The related videos next to the video. */
@Composable
fun RelatedColumn(host: VideoPageHost, modifier: Modifier = Modifier) {
    Surface(modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
        LazyColumn(Modifier.fillMaxSize()) {
            items(host.controller.state.related, key = { it.id }, contentType = { "related" }) {
                RelatedCard(it, host)
            }
        }
    }
}

/** Compact single-column Up Next list for the desktop Watch right panel. */
@Composable
fun CompactRelatedColumn(host: VideoPageHost, modifier: Modifier = Modifier) {
    Surface(modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
        LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(vertical = 4.dp)) {
            items(host.controller.state.related, key = { it.id }, contentType = { "related_row" }) {
                RelatedCompactRow(it, host)
            }
        }
    }
}

@Composable
private fun RelatedCompactRow(video: RelatedVideo, host: VideoPageHost) {
    val item = video.item
    LaunchedEffect(video.id) { host.controller.loadLabel(video.id) }
    MediaRow(
        MediaRowContent(
            title = item.title.orEmpty(),
            details = listOf(host.video.format.details(item)),
            thumbnailUrl = item.thumbnail,
            badge = videoBadge(item),
            progress = watchedPart(video.positionMillis, item.duration),
        ),
        host.images,
        { host.video.openVideo(item) },
        { host.video.showOptions(item) },
        trailing = { Label(video.label) },
    )
}

@Composable
private fun RelatedCard(
    video: RelatedVideo,
    host: VideoPageHost,
    modifier: Modifier = Modifier,
) {
    val item = video.item
    LaunchedEffect(video.id) { host.controller.loadLabel(video.id) }
    MediaCard(
        MediaRowContent(
            title = item.title.orEmpty(),
            details = listOf(host.video.format.details(item)),
            thumbnailUrl = item.thumbnail,
            badge = videoBadge(item),
            progress = watchedPart(video.positionMillis, item.duration),
        ),
        host.images,
        { host.video.openVideo(item) },
        { host.video.showOptions(item) },
        modifier,
        leading = {
            item.uploaderAvatar?.let {
                val open = { host.video.openChannel(item.uploaderUrl) }
                Avatar(it, item.uploaderName.orEmpty(), host.images, open)
            }
        },
        overlay = { Label(video.label) },
    )
}

@Composable
private fun Label(category: String?) {
    val label = sponsorLabel(category) ?: return
    Icon(
        painterResource(label.icon),
        stringResource(label.title),
        Modifier.padding(TubikSpacing.Xs).background(Scrim, CircleShape).padding(6.dp).size(16.dp),
        tint = Color.White,
    )
}
