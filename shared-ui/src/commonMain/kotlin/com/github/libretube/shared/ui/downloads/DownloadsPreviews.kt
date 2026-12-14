// Previews are only called by the generated screenshot tests; detekt recognizes @Preview itself but
// not multi-preview annotations.
@file:Suppress("UnusedPrivateFunction")

package com.github.libretube.shared.ui.downloads

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.tooling.preview.Preview
import com.github.libretube.db.obj.Download
import com.github.libretube.db.obj.DownloadItem
import com.github.libretube.db.obj.DownloadWithItems
import com.github.libretube.enums.FileType
import com.github.libretube.shared.ui.browse.BrowseLayout
import com.github.libretube.shared.ui.theme.PreviewScreens
import com.github.libretube.shared.ui.theme.TubikTheme

private const val Length = 754L
private const val Halfway = 300_000L
private const val Size = 100L

private object PreviewDownloadsHost : DownloadsHost {
    override fun play(row: DownloadRow, state: DownloadsState) = Unit

    override fun shuffle(state: DownloadsState) = Unit

    override fun showOptions(row: DownloadRow, state: DownloadsState, onDelete: () -> Unit) = Unit

    override fun details(download: Download) = "Nov 30, 2026"

    override fun formatSize(bytes: Long) = "$bytes MB"
}

private fun row(id: Int, title: String, bytes: Long, size: Long = Size) =
    DownloadRow(
        DownloadWithItems(
            Download("$id", title, uploader = "Science Kids", duration = Length),
            listOf(DownloadItem(id, FileType.VIDEO, "$id", "$id", "$id", downloadSize = size)),
        ),
        mapOf(id to bytes),
        Halfway.takeIf { bytes == size },
    )

private val PreviewState =
    DownloadsState(
        rows =
            listOf(
                row(1, "Volcanoes", Size),
                row(2, "How planets form, and a title that needs more than two lines", Size / 2),
                row(3, "Paused", Size / 4),
                row(4, "Just started", 0, size = -1),
            ),
        sort = DownloadSort.OLDEST,
        active = setOf(2, 4),
        isLoading = false,
    )

@Composable
private fun PreviewDownloads(state: DownloadsState) {
    TubikTheme(isSystemInDarkTheme()) {
        DownloadsContent(
            state,
            PreviewDownloadsHost,
            BrowseLayout(),
            DownloadsActions({}, DownloadsOrder({}, {}), {}, DownloadsResume({}, {}), {}, {}),
        )
    }
}

@Preview(name = "NarrowLargeText", widthDp = 320, heightDp = 640, fontScale = 2f)
@PreviewScreens
@Composable
private fun DownloadsPreview() = PreviewDownloads(PreviewState)

@PreviewScreens
@Composable
private fun DownloadPlaylistsPreview() =
    PreviewDownloads(
        PreviewState.copy(
            tab = DownloadTab.PLAYLIST,
            playlists =
                listOf(
                    DownloadPlaylistRow("PL", "Space lectures", "All of them", null, setOf("1")),
                    DownloadPlaylistRow("7", "Bedtime", "", null, setOf("1", "2")),
                ),
        ),
    )

@PreviewScreens
@Composable
private fun DownloadsEmptyPreview() = PreviewDownloads(DownloadsState(isLoading = false))
