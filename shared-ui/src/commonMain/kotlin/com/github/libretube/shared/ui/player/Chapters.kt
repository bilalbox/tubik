package com.github.libretube.shared.ui.player

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.selection.selectable
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.github.libretube.api.obj.ChapterSegment
import com.github.libretube.shared.ui.browse.MediaImages
import com.github.libretube.shared.ui.browse.formatDuration
import com.github.libretube.shared.ui.resources.Res
import com.github.libretube.shared.ui.resources.chapters
import com.github.libretube.shared.ui.resources.duration_span
import org.jetbrains.compose.resources.stringResource

private const val MillisPerSecond = 1000L
private const val ImageRatio = 16f / 9f

/** @property current -1 if none is being played */
data class ChapterList(
    val chapters: List<ChapterSegment> = emptyList(),
    val current: Int = -1,
    val videoSeconds: Long = 0,
) {
    /** A highlight lies within a chapter, which goes on after it. */
    fun secondsOf(index: Int): Long {
        val chapter = chapters[index]
        val end =
            if (chapter.isHighlight) {
                minOf(chapter.start + ChapterSegment.HIGHLIGHT_LENGTH, videoSeconds)
            } else {
                var nextStart: Long? = null
                for (i in (index + 1) until chapters.size) {
                    if (!chapters[i].isHighlight) {
                        nextStart = chapters[i].start
                        break
                    }
                }
                nextStart ?: videoSeconds
            }
        return (end - chapter.start).coerceAtLeast(0)
    }
}

/** @param highlightImage shows the picture of a highlight, which has no address to load it from */
@Composable
fun ChaptersContent(
    list: ChapterList,
    images: MediaImages?,
    onSeek: (positionMillis: Long) -> Unit,
    modifier: Modifier = Modifier,
    showTitle: Boolean = true,
    highlightImage: @Composable (ChapterSegment, Modifier) -> Unit = { _, _ -> },
) {
    val state = rememberLazyListState(list.current.coerceAtLeast(0))
    Column(modifier.fillMaxWidth()) {
        if (showTitle) SheetTitle(Res.string.chapters)
        LazyColumn(Modifier.fillMaxWidth(), state) {
            itemsIndexed(
                list.chapters,
                key = { index, chapter -> "${chapter.start}_$index" },
                contentType = { _, _ -> "chapter" },
            ) { index, chapter ->
                ChapterRow(
                    chapter,
                    list.secondsOf(index),
                    index == list.current,
                    { onSeek(chapter.start * MillisPerSecond) },
                ) { imageModifier ->
                    if (chapter.isHighlight) highlightImage(chapter, imageModifier)
                    else if (chapter.image.isNotEmpty()) images?.Show(chapter.image, imageModifier)
                }
            }
        }
    }
}

@Composable
private fun ChapterRow(
    chapter: ChapterSegment,
    seconds: Long,
    isCurrent: Boolean,
    onClick: () -> Unit,
    image: @Composable (Modifier) -> Unit,
) {
    val color = MaterialTheme.colorScheme.secondaryContainer.takeIf { isCurrent }
    Row(
        Modifier.fillMaxWidth()
            .background(color ?: Color.Transparent)
            .selectable(isCurrent, onClick = onClick)
            .padding(horizontal = 24.dp, vertical = 8.dp),
        Arrangement.spacedBy(16.dp),
        Alignment.CenterVertically,
    ) {
        Row(Modifier.width(112.dp).aspectRatio(ImageRatio).clip(MaterialTheme.shapes.small)) {
            image(Modifier.weight(1f))
        }
        Column(Modifier.weight(1f)) {
            Text(chapter.title, maxLines = 2, overflow = TextOverflow.Ellipsis)
            Text(
                formatDuration(chapter.start),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                style = MaterialTheme.typography.bodySmall,
            )
            Text(
                stringResource(Res.string.duration_span, formatDuration(seconds)),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                style = MaterialTheme.typography.bodySmall,
            )
        }
    }
}
