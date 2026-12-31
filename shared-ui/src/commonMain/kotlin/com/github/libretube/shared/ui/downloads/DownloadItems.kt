package com.github.libretube.shared.ui.downloads

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.github.libretube.db.obj.pathToFileUri
import com.github.libretube.shared.ui.browse.IconAndText
import com.github.libretube.shared.ui.browse.MediaImages
import com.github.libretube.shared.ui.browse.MediaRow
import com.github.libretube.shared.ui.browse.MediaRowContent
import com.github.libretube.shared.ui.browse.OrderMenu
import com.github.libretube.shared.ui.browse.SwipeToRemove
import com.github.libretube.shared.ui.browse.formatDuration
import com.github.libretube.shared.ui.browse.watchedPart
import com.github.libretube.shared.ui.resources.Res
import com.github.libretube.shared.ui.resources.alphabetic
import com.github.libretube.shared.ui.resources.audio
import com.github.libretube.shared.ui.resources.duration
import com.github.libretube.shared.ui.resources.ic_download
import com.github.libretube.shared.ui.resources.ic_pause
import com.github.libretube.shared.ui.resources.ic_shuffle
import com.github.libretube.shared.ui.resources.least_recent
import com.github.libretube.shared.ui.resources.most_recent
import com.github.libretube.shared.ui.resources.pause
import com.github.libretube.shared.ui.resources.playlists
import com.github.libretube.shared.ui.resources.resume
import com.github.libretube.shared.ui.resources.resume_all
import com.github.libretube.shared.ui.resources.shuffle
import com.github.libretube.shared.ui.resources.sort_channel
import com.github.libretube.shared.ui.resources.sort_size
import com.github.libretube.shared.ui.resources.unknown
import com.github.libretube.shared.ui.resources.video
import com.github.libretube.shared.ui.theme.TubikSpacing
import org.jetbrains.compose.resources.StringResource
import org.jetbrains.compose.resources.painterResource
import org.jetbrains.compose.resources.stringResource

internal val DownloadTab.title: StringResource
    get() =
        when (this) {
            DownloadTab.VIDEO -> Res.string.video
            DownloadTab.AUDIO -> Res.string.audio
            DownloadTab.PLAYLIST -> Res.string.playlists
        }

@Composable
internal fun DownloadsHeader(
    state: DownloadsState,
    actions: DownloadsActions,
    onShuffle: () -> Unit,
) {
    Column(
        Modifier.fillMaxWidth().padding(horizontal = TubikSpacing.Page, vertical = TubikSpacing.Sm),
    ) {
        if (!state.showsPlaylists) {
            state.playlist?.let {
                Text(it.title, style = MaterialTheme.typography.titleLarge)
            }
        }
        FlowRow(
            Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(TubikSpacing.Sm),
            verticalArrangement = Arrangement.spacedBy(TubikSpacing.Xs),
        ) {
            if (!state.showsPlaylists && state.shown.isNotEmpty()) {
                FilledTonalButton(onShuffle) {
                    IconAndText(Res.drawable.ic_shuffle, stringResource(Res.string.shuffle))
                }
            }
            if (state.canResume) {
                OutlinedButton(actions.resume.all) {
                    Text(stringResource(Res.string.resume_all))
                }
            }
            Order(state, actions.order)
        }
    }
}

@Composable
private fun Order(state: DownloadsState, order: DownloadsOrder) {
    if (state.showsPlaylists) {
        OrderMenu(
            listOf(false, true),
            state.newestPlaylistsFirst,
            { if (it) Res.string.most_recent else Res.string.least_recent },
            order.sortPlaylists,
        )
    } else {
        OrderMenu(DownloadSort.entries, state.sort, { it.title }, order.changeSort)
    }
}

private val DownloadSort.title: StringResource
    get() =
        when (this) {
            DownloadSort.OLDEST -> Res.string.least_recent
            DownloadSort.NEWEST -> Res.string.most_recent
            DownloadSort.ALPHABETIC -> Res.string.alphabetic
            DownloadSort.DURATION -> Res.string.duration
            DownloadSort.CHANNEL -> Res.string.sort_channel
            DownloadSort.SIZE -> Res.string.sort_size
        }

/** Swiping asks first, so the row has to come back. */
@Composable
private fun SwipeToAsk(onSwipe: () -> Unit, content: @Composable () -> Unit) {
    var swipes by remember { mutableIntStateOf(0) }
    key(swipes) {
        SwipeToRemove({
            swipes++
            onSwipe()
        }) {
            content()
        }
    }
}

@Composable
internal fun DownloadItem(
    row: DownloadRow,
    state: DownloadsState,
    host: DownloadsHost,
    images: MediaImages?,
    actions: DownloadsActions,
) {
    val confirm = { actions.confirmDeletion(Deletion.Video(row)) }
    val download = row.download
    SwipeToAsk(confirm) {
        MediaRow(
            MediaRowContent(
                title = download.title,
                details = listOf(host.details(download), download.uploader, size(row, host)),
                thumbnailUrl = download.thumbnailPath?.let(::pathToFileUri),
                badge = download.duration?.takeIf { row.isComplete }?.let(::formatDuration),
                progress = watchedPart(row.positionMillis, download.duration),
            ),
            images,
            { host.play(row, state) },
            { host.showOptions(row, state, confirm) },
            trailing = { if (!row.isComplete) Progress(row, state.isActive(row), actions) },
        )
    }
}

@Composable
private fun size(row: DownloadRow, host: DownloadsHost): String {
    val total =
        if (row.totalBytes > 0) host.formatSize(row.totalBytes)
        else stringResource(Res.string.unknown)
    return if (row.isComplete) total else "${host.formatSize(row.currentBytes)} / $total"
}

@Composable
private fun Progress(row: DownloadRow, isActive: Boolean, actions: DownloadsActions) {
    Box(contentAlignment = Alignment.Center) {
        if (row.totalBytes > 0) {
            val progress = row.currentBytes.toFloat() / row.totalBytes
            CircularProgressIndicator({ progress }, Modifier.size(40.dp))
        } else if (isActive) {
            CircularProgressIndicator(Modifier.size(40.dp))
        }
        IconButton({ actions.resume.toggle(row) }) {
            val (icon, label) =
                if (isActive) Res.drawable.ic_pause to Res.string.pause
                else Res.drawable.ic_download to Res.string.resume
            Icon(painterResource(icon), stringResource(label), Modifier.size(20.dp))
        }
    }
}

@Composable
internal fun DownloadPlaylistItem(
    row: DownloadPlaylistRow,
    images: MediaImages?,
    actions: DownloadsActions,
) {
    val confirm = { actions.confirmDeletion(Deletion.Playlist(row)) }
    SwipeToAsk(confirm) {
        MediaRow(
            MediaRowContent(
                title = row.title,
                details = listOf(row.description),
                thumbnailUrl = row.thumbnailPath?.let(::pathToFileUri),
                badge = row.videoIds.size.toString(),
            ),
            images,
            { actions.openPlaylist(row) },
            confirm,
        )
    }
}
