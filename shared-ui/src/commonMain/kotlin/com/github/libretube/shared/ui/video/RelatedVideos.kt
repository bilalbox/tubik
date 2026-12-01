package com.github.libretube.shared.ui.video

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.github.libretube.shared.ui.browse.Avatar
import com.github.libretube.shared.ui.browse.MediaCard
import com.github.libretube.shared.ui.browse.MediaRowContent
import com.github.libretube.shared.ui.browse.videoBadge
import com.github.libretube.shared.ui.browse.watchedPart
import org.jetbrains.compose.resources.painterResource
import org.jetbrains.compose.resources.stringResource

private val CardWidth = 250.dp

@Composable
internal fun RelatedRow(host: VideoPageHost, modifier: Modifier = Modifier) {
    val related = host.controller.state.related
    if (related.isEmpty()) return
    LazyRow(modifier.fillMaxWidth(), contentPadding = PaddingValues(vertical = 8.dp)) {
        items(related, { it.id }) { RelatedCard(it, host, Modifier.width(CardWidth)) }
    }
}

/** The related videos next to the video. */
@Composable
fun RelatedColumn(host: VideoPageHost, modifier: Modifier = Modifier) {
    Surface(modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
        LazyColumn(Modifier.fillMaxSize()) {
            items(host.controller.state.related, { it.id }) { RelatedCard(it, host) }
        }
    }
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
    val colors = MaterialTheme.colorScheme
    Row(
        Modifier.padding(6.dp)
            .background(colors.secondaryContainer, RoundedCornerShape(8.dp))
            .padding(horizontal = 8.dp, vertical = 4.dp),
    ) {
        Icon(
            painterResource(label.icon),
            stringResource(label.title),
            Modifier.size(20.dp),
            tint = colors.onSecondaryContainer,
        )
    }
}
