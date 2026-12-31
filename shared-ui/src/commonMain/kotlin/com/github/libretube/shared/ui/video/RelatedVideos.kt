package com.github.libretube.shared.ui.video

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.onVisibilityChanged
import androidx.compose.ui.unit.dp
import com.github.libretube.shared.ui.browse.MediaRow
import com.github.libretube.shared.ui.browse.MediaRowContent
import com.github.libretube.shared.ui.browse.Scrim
import com.github.libretube.shared.ui.browse.SectionHeading
import com.github.libretube.shared.ui.browse.videoBadge
import com.github.libretube.shared.ui.browse.watchedPart
import com.github.libretube.shared.ui.resources.Res
import com.github.libretube.shared.ui.resources.related_streams
import com.github.libretube.shared.ui.theme.TubikSpacing
import org.jetbrains.compose.resources.painterResource
import org.jetbrains.compose.resources.stringResource

/** The related videos below the video, which scroll with everything else there. */
@Composable
internal fun RelatedList(host: VideoPageHost) {
    val related = host.controller.state.related
    if (related.isEmpty()) return
    SectionHeading(stringResource(Res.string.related_streams))
    related.forEach { key(it.id) { RelatedRow(it, host) } }
}

/** The related videos next to the video. */
@Composable
fun RelatedColumn(host: VideoPageHost, modifier: Modifier = Modifier) {
    Surface(modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
        LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(vertical = 4.dp)) {
            items(host.controller.state.related, key = { it.id }, contentType = { "related" }) {
                RelatedRow(it, host)
            }
        }
    }
}

@Composable
private fun RelatedRow(video: RelatedVideo, host: VideoPageHost) {
    val item = video.item
    // its picture and label are only requested once it is scrolled to
    var wasVisible by remember { mutableStateOf(false) }
    if (wasVisible) LaunchedEffect(video.id) { host.controller.loadLabel(video.id) }
    MediaRow(
        MediaRowContent(
            title = item.title.orEmpty(),
            details = listOf(host.video.format.details(item)),
            thumbnailUrl = item.thumbnail,
            badge = videoBadge(item),
            progress = watchedPart(video.positionMillis, item.duration),
        ),
        host.images.takeIf { wasVisible },
        { host.video.openVideo(item) },
        { host.video.showOptions(item) },
        Modifier.onVisibilityChanged { if (it) wasVisible = true },
        trailing = { Label(video.label) },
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
