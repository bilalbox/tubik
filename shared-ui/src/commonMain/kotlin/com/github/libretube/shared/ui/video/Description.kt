package com.github.libretube.shared.ui.video

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SuggestionChip
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLinkStyles
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.github.libretube.api.obj.MetaInfo
import com.github.libretube.api.obj.Streams
import com.github.libretube.shared.ui.resources.Res
import com.github.libretube.shared.ui.resources.category
import com.github.libretube.shared.ui.resources.ic_arrow_down
import com.github.libretube.shared.ui.resources.ic_dislike
import com.github.libretube.shared.ui.resources.ic_like
import com.github.libretube.shared.ui.resources.license
import com.github.libretube.shared.ui.resources.normal_views
import com.github.libretube.shared.ui.resources.visibility
import com.github.libretube.shared.ui.resources.visibility_public
import com.github.libretube.shared.ui.resources.visibility_unlisted
import com.github.libretube.shared.ui.theme.TubikSpacing
import org.jetbrains.compose.resources.DrawableResource
import org.jetbrains.compose.resources.painterResource
import org.jetbrains.compose.resources.stringResource

private const val CollapsedTitleLines = 2
private const val UpsideDown = 180f
private const val Separator = " · "

@Composable
internal fun rememberLinks(open: (String) -> Unit): Links {
    val color = MaterialTheme.colorScheme.primary
    return remember(color, open) { Links(TextLinkStyles(SpanStyle(color = color)), open) }
}

/** The title of the video and, once that was clicked, its description. */
@Composable
internal fun Description(
    video: VideoDetails,
    label: String?,
    host: VideoHost,
    modifier: Modifier = Modifier,
    startExpanded: Boolean = false,
) {
    var isExpanded by rememberSaveable(video.id) { mutableStateOf(startExpanded) }
    Column(modifier.fillMaxWidth()) {
        sponsorLabel(label)?.let { sponsor ->
            SponsorChip(sponsor, Modifier.padding(start = TubikSpacing.Page, top = TubikSpacing.Sm))
        }
        Summary(video.streams, isExpanded, host) { isExpanded = !isExpanded }
        if (isExpanded) Details(video.streams, host)
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun Summary(
    streams: Streams,
    isExpanded: Boolean,
    host: VideoHost,
    onToggle: () -> Unit,
) {
    Column(
        Modifier.fillMaxWidth()
            .combinedClickable(onClick = onToggle, onLongClick = { host.copy(streams.title) })
            .padding(horizontal = TubikSpacing.Page, vertical = TubikSpacing.Md),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                streams.title,
                Modifier.weight(1f).padding(end = 8.dp),
                maxLines = if (isExpanded) Int.MAX_VALUE else CollapsedTitleLines,
                overflow = TextOverflow.Ellipsis,
                style = MaterialTheme.typography.titleMedium,
            )
            Icon(
                painterResource(Res.drawable.ic_arrow_down),
                contentDescription = null,
                modifier = Modifier.rotate(if (isExpanded) UpsideDown else 0f),
            )
        }
        Row(
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                viewsAndDate(streams, isExpanded, host),
                Modifier.weight(1f),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                style = MaterialTheme.typography.bodyMedium,
            )
            Votes(Res.drawable.ic_like, streams.likes, host)
            if (streams.dislikes >= 0) Votes(Res.drawable.ic_dislike, streams.dislikes, host)
        }
    }
}

@Composable
private fun viewsAndDate(streams: Streams, isExpanded: Boolean, host: VideoHost): String {
    val date =
        if (isExpanded)
            streams.uploadTimestamp?.let { host.format.formatDate(it.toEpochMilliseconds()) }
        else streams.uploaded?.takeIf { it > 0 }?.let(host.format::formatAge)
    val views =
        if (isExpanded) host.format.formatFullCount(streams.views)
        else host.format.formatCount(streams.views)
    return stringResource(Res.string.normal_views, views, date?.let { Separator + it }.orEmpty())
}

@Composable
private fun Votes(icon: DrawableResource, count: Long, host: VideoHost) {
    Row(
        horizontalArrangement = Arrangement.spacedBy(4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(painterResource(icon), contentDescription = null, modifier = Modifier.size(14.dp))
        Text(host.format.formatCount(count), style = MaterialTheme.typography.bodyMedium)
    }
}

@Composable
private fun Details(streams: Streams, host: VideoHost) {
    val links = rememberLinks(host::openLink)
    val text = remember(streams.description, links) { descriptionText(streams.description, links) }
    val metaInfo = remember(streams.metaInfo, links) { htmlText(metaInfoHtml(streams), links) }
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        val modifier = Modifier.padding(horizontal = TubikSpacing.Page)
        val style = MaterialTheme.typography.bodyMedium
        if (metaInfo.isNotBlank()) Text(metaInfo, modifier, style = style)
        Tags(streams.tags, host)
        SelectionContainer { Text(text, modifier, style = style) }
        SelectionContainer { Text(information(streams), modifier, style = style) }
    }
}

@Composable
private fun Tags(tags: List<String>, host: VideoHost) {
    if (tags.isEmpty()) return
    Row(
        Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = TubikSpacing.Page),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        tags.forEach { SuggestionChip({ host.search(it) }, { Text(it) }) }
    }
}

private fun metaInfoHtml(streams: Streams) =
    streams.metaInfo.joinToString("<br><br>") { info ->
        val links = info.urls.mapIndexed { index, url -> metaLink(info, index, url) }
        escape(info.description.ifBlank { info.title }) + " " + links.joinToString(", ")
    }

private fun metaLink(info: MetaInfo, index: Int, url: String) =
    "<a href=\"${escape(url)}\">${escape(info.urlTexts.getOrNull(index).orEmpty())}</a>"

private fun escape(text: String) =
    text.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;").replace("\"", "&quot;")

@Composable
private fun information(streams: Streams): String {
    val shownTo =
        when (streams.visibility) {
            "public" -> stringResource(Res.string.visibility_public)
            "unlisted" -> stringResource(Res.string.visibility_unlisted)
            // there may be more of them in the future
            else -> streams.visibility.replaceFirstChar { it.titlecase() }
        }
    return listOf(
            stringResource(Res.string.category) to streams.category,
            stringResource(Res.string.license) to streams.license,
            stringResource(Res.string.visibility) to shownTo,
        )
        .joinToString("\n") { (name, value) -> "$name: $value" }
}
