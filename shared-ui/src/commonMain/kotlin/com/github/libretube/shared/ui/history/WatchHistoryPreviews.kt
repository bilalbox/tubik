// Previews are only called by the generated screenshot tests; detekt recognizes @Preview itself but
// not multi-preview annotations.
@file:Suppress("UnusedPrivateFunction")

package com.github.libretube.shared.ui.history

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.runtime.Composable
import com.github.libretube.api.obj.StreamItem
import com.github.libretube.api.obj.WatchHistoryEntry
import com.github.libretube.api.obj.WatchHistoryEntryMetadata
import com.github.libretube.enums.WatchHistoryStatus
import com.github.libretube.shared.ui.browse.BrowseLayout
import com.github.libretube.shared.ui.theme.PreviewScreens
import com.github.libretube.shared.ui.theme.TubikTheme

private object PreviewHost : WatchHistoryHost {
    override fun open(row: HistoryRow) = Unit

    override fun openChannel(row: HistoryRow) = Unit

    override fun showOptions(row: HistoryRow) = Unit

    override fun playAll(rows: List<HistoryRow>) = Unit

    override fun formatDate(epochMillis: Long) = "Nov 30, 2026"
}

private fun row(id: String, title: String, duration: Long, position: Long, downloaded: Boolean) =
    HistoryRow(
        WatchHistoryEntry(
            WatchHistoryEntryMetadata(id, addedDate = 0, finished = false),
            StreamItem(
                url = id,
                title = title,
                uploaderName = "Science Kids",
                uploaderAvatar = "avatar",
                duration = duration,
            ),
        ),
        downloaded,
        position,
    )

private val PreviewRows =
    listOf(
        row("a", "How planets form", 754, 300_000, downloaded = true),
        row("b", "A long title that has to be cut off after two lines at most", 5025, 0, false),
        row("c", "Watched to the end", 60, Long.MAX_VALUE, downloaded = false),
    )

@Composable
private fun PreviewHistory(rows: List<HistoryRow>, status: WatchHistoryStatus) {
    TubikTheme(isSystemInDarkTheme()) {
        WatchHistoryContent(
            WatchHistoryState(rows, isLoading = false, status),
            PreviewHost,
            BrowseLayout(),
            WatchHistoryActions({ _, _ -> }, {}, {}),
        )
    }
}

@PreviewScreens
@Composable
private fun WatchHistoryPreview() = PreviewHistory(PreviewRows, WatchHistoryStatus.ALL)

/** What the Allowlist leaves when nothing in the history belongs to an Allowed Channel. */
@PreviewScreens
@Composable
private fun WatchHistoryEmptyPreview() =
    PreviewHistory(emptyList(), WatchHistoryStatus.CONTINUE_WATCHING)
