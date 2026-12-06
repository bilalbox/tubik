package com.github.libretube.shared.ui.downloads

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.PrimaryScrollableTabRow
import androidx.compose.material3.Tab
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
import com.github.libretube.shared.ui.resources.delete_all
import com.github.libretube.shared.ui.resources.duration
import com.github.libretube.shared.ui.resources.ic_delete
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
import org.jetbrains.compose.resources.StringResource
import org.jetbrains.compose.resources.painterResource
import org.jetbrains.compose.resources.stringResource

@Composable
internal fun DownloadTabs(state: DownloadsState, actions: DownloadsActions) {
    PrimaryScrollableTabRow(state.tab.ordinal, edgePadding = 0.dp) {
        DownloadTab.entries.forEach { tab ->
            val title =
                when (tab) {
                    DownloadTab.VIDEO -> Res.string.video
                    DownloadTab.AUDIO -> Res.string.audio
                    DownloadTab.PLAYLIST -> Res.string.playlists
                }
            Tab(
                tab == state.tab,
                { actions.selectTab(tab) },
                text = { Text(stringResource(title), maxLines = 1) },
                unselectedContentColor = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
internal fun DownloadsHeader(
    state: DownloadsState,
    actions: DownloadsActions,
    host: DownloadsHost? = null,
    showInlineActions: Boolean = false,
) {
    Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp)) {
        if (!state.showsPlaylists) {
            state.playlist?.let {
                Text(it.title, style = MaterialTheme.typography.titleLarge)
            }
        }
        FlowRow(
            Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            if (state.showsPlaylists) {
                OrderMenu(
                    listOf(false, true),
                    state.newestPlaylistsFirst,
                    { if (it) Res.string.most_recent else Res.string.least_recent },
                    actions.order.sortPlaylists,
                )
            } else {
                OrderMenu(DownloadSort.entries, state.sort, { it.title }, actions.order.changeSort)
            }
            if (state.canResume) {
                FilledTonalButton(actions.resume.all) {
                    Text(stringResource(Res.string.resume_all))
                }
            }
            if (showInlineActions && host != null && state.hasInlineVideoActions()) {
                Spacer(Modifier.weight(1f))
                OutlinedButton({ actions.confirmDeletion(Deletion.All) }) {
                    Icon(
                        painterResource(Res.drawable.ic_delete),
                        contentDescription = stringResource(Res.string.delete_all),
                        modifier = Modifier.size(18.dp),
                    )
                    Text(stringResource(Res.string.delete_all), Modifier.padding(start = 6.dp))
                }
                FilledTonalButton({ host.shuffle(state) }) {
                    Icon(
                        painterResource(Res.drawable.ic_shuffle),
                        contentDescription = stringResource(Res.string.shuffle),
                        modifier = Modifier.size(18.dp),
                    )
                    Text(stringResource(Res.string.shuffle), Modifier.padding(start = 6.dp))
                }
            }
        }
    }
}

private fun DownloadsState.hasInlineVideoActions(): Boolean = !showsPlaylists && shown.isNotEmpty()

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
