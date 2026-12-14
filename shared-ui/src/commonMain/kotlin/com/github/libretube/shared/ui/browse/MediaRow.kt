package com.github.libretube.shared.ui.browse

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.github.libretube.shared.ui.resources.Res
import com.github.libretube.shared.ui.resources.downloads
import com.github.libretube.shared.ui.resources.ic_download_filled
import com.github.libretube.shared.ui.theme.TubikScrims
import org.jetbrains.compose.resources.painterResource
import org.jetbrains.compose.resources.stringResource

private val ThumbnailWidth = 144.dp
private val CompactThumbnailWidth = 112.dp
private const val LargeFontScale = 1.3f
private const val ThumbnailRatio = 16f / 9f
internal val Scrim = TubikScrims.Badge

/**
 * What a row about a video, playlist or Series shows.
 *
 * @property badge the duration or video count on the thumbnail
 * @property progress the watched part, from 0 to 1, or null if nothing was watched
 */
data class MediaRowContent(
    val title: String,
    val details: List<String> = emptyList(),
    val thumbnailUrl: String? = null,
    val badge: String? = null,
    val progress: Float? = null,
    val isDownloaded: Boolean = false,
    val hasDot: Boolean = false,
)

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun MediaRow(
    content: MediaRowContent,
    images: MediaImages?,
    onClick: () -> Unit,
    onLongClick: () -> Unit,
    modifier: Modifier = Modifier,
    trailing: @Composable () -> Unit = {},
) {
    Row(
        modifier
            .fillMaxWidth()
            .onSecondaryClick(onLongClick)
            .combinedClickable(onClick = onClick, onLongClick = onLongClick)
            .padding(horizontal = 16.dp, vertical = 6.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        val thumbnailWidth =
            if (LocalDensity.current.fontScale > LargeFontScale) CompactThumbnailWidth
            else ThumbnailWidth
        Thumbnail(content, images, Modifier.width(thumbnailWidth))
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Row(
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    content.title,
                    Modifier.weight(1f, fill = false),
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    style = MaterialTheme.typography.titleSmall,
                )
                if (content.hasDot) {
                    Box(
                        Modifier.size(8.dp)
                            .background(MaterialTheme.colorScheme.primary, CircleShape),
                    )
                }
            }
            content.details
                .filter { it.isNotBlank() }
                .forEach {
                    Text(
                        it,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                        style = MaterialTheme.typography.bodySmall,
                    )
                }
        }
        trailing()
    }
}

@Composable
internal fun Thumbnail(
    content: MediaRowContent,
    images: MediaImages?,
    modifier: Modifier = Modifier,
    overlay: @Composable () -> Unit = {},
) {
    Box(
        modifier
            .aspectRatio(ThumbnailRatio)
            .clip(RoundedCornerShape(8.dp))
            .background(MaterialTheme.colorScheme.surfaceVariant),
    ) {
        val url = content.thumbnailUrl
        if (images != null && !url.isNullOrEmpty()) images.Show(url, Modifier.fillMaxSize())

        overlay()
        if (content.isDownloaded) {
            Icon(
                painterResource(Res.drawable.ic_download_filled),
                contentDescription = stringResource(Res.string.downloads),
                modifier =
                    Modifier.align(Alignment.TopEnd)
                        .padding(4.dp)
                        .background(Scrim, CircleShape)
                        .padding(4.dp)
                        .size(14.dp),
                tint = Color.White,
            )
        }
        content.badge?.let {
            Text(
                it,
                Modifier.align(Alignment.BottomEnd)
                    .padding(4.dp)
                    .background(Scrim, RoundedCornerShape(4.dp))
                    .padding(horizontal = 4.dp, vertical = 1.dp),
                color = Color.White,
                style = MaterialTheme.typography.labelSmall,
            )
        }
        content.progress?.let {
            Box(
                Modifier.align(Alignment.BottomStart)
                    .fillMaxWidth()
                    .height(3.dp)
                    .background(TubikScrims.TrackDark),
            )
            Box(
                Modifier.align(Alignment.BottomStart)
                    .fillMaxWidth(it.coerceIn(0f, 1f))
                    .height(3.dp)
                    .background(MaterialTheme.colorScheme.primary),
            )
        }
    }
}

/** The watched part of a video for [MediaRowContent.progress]. */
fun watchedPart(positionMillis: Long?, durationSeconds: Long?): Float? {
    val watchedSeconds = (positionMillis ?: 0L) / MillisPerSecond
    if (durationSeconds == null || durationSeconds <= 0L || watchedSeconds <= 0L) return null
    return (watchedSeconds.toFloat() / durationSeconds).coerceAtMost(1f)
}

/** "48:12" or "1:02:03". */
fun formatDuration(seconds: Long): String {
    val hours = seconds / SecondsPerHour
    val minutes = seconds % SecondsPerHour / SecondsPerMinute
    val rest = (seconds % SecondsPerMinute).toString().padStart(2, '0')
    return if (hours == 0L) "$minutes:$rest"
    else "$hours:${minutes.toString().padStart(2, '0')}:$rest"
}

private const val MillisPerSecond = 1000L
private const val SecondsPerMinute = 60L
private const val SecondsPerHour = 3600L
