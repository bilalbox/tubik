package com.github.libretube.desktop

import androidx.compose.runtime.Composable
import com.github.libretube.db.obj.Download
import com.github.libretube.domain.DomainRuntime
import com.github.libretube.domain.PlaybackQueue
import com.github.libretube.extensions.toID
import com.github.libretube.extensions.toMillis
import com.github.libretube.repo.UserDataRepository
import com.github.libretube.shared.ui.app.BrowsePage
import com.github.libretube.shared.ui.app.PageEnv
import com.github.libretube.shared.ui.app.PlayRequest
import com.github.libretube.shared.ui.app.ShowsPlaylist
import com.github.libretube.shared.ui.browse.BrowseLayout
import com.github.libretube.shared.ui.downloads.DownloadOption
import com.github.libretube.shared.ui.downloads.DownloadRow
import com.github.libretube.shared.ui.downloads.DownloadTab
import com.github.libretube.shared.ui.downloads.DownloadsController
import com.github.libretube.shared.ui.downloads.DownloadsHost
import com.github.libretube.shared.ui.downloads.DownloadsScreen
import com.github.libretube.shared.ui.downloads.DownloadsSource
import com.github.libretube.shared.ui.downloads.DownloadsState
import com.github.libretube.shared.ui.downloads.downloadOptions
import com.github.libretube.shared.ui.downloads.screenActions
import com.github.libretube.shared.ui.downloads.toSheetItem
import com.github.libretube.shared.ui.navigation.ScreenAction
import com.github.libretube.util.AccessControl
import java.util.Locale
import kotlin.math.log2
import kotlin.math.pow

/**
 * Desktop Downloads tab: shared [DownloadsScreen] over [DesktopDownloadController]. Skips
 * Android-only options (EXPORT via MediaStore, PLAY_ON_BACKGROUND service).
 */
class DesktopDownloadsPage(
    env: PageEnv,
    private val downloads: DesktopDownloadController,
) : BrowsePage(env), ShowsPlaylist {
    private val controller by lazy {
        DownloadsController(
            scope,
            DownloadsSource(
                { DomainRuntime.database().downloadDao() },
                UserDataRepository.instance,
                AccessControl.instance,
                downloads,
            ),
            downloads,
            platform.settings,
        )
    }

    private val format = DesktopVideoFormat()

    override val actions: List<ScreenAction>
        get() = controller.screenActions

    @Composable
    override fun Screen(layout: BrowseLayout) =
        DownloadsScreen(controller, host, layout, gridState = gridState)

    override val isPlaylistOpen: Boolean
        get() = controller.state.tab == DownloadTab.PLAYLIST && controller.state.playlist != null

    override fun closePlaylist() = controller.closePlaylist()

    override fun search(query: String) = controller.search(query)

    override fun onShown() {
        controller.onShown()
        downloads.start()
    }

    override fun onHidden() = downloads.stop()

    /** Queues the downloads that are shown, in the order they are shown in. */
    private fun play(row: DownloadRow, rows: List<DownloadRow>, audioOnly: Boolean = false) {
        PlaybackQueue.instance.replace(rows.map { it.download.toStreamItem() })
        platform.play(
            downloadPlayRequest(
                videoId = row.id,
                ownerChannelId = row.download.uploaderUrl?.toID(),
                audioOnly = audioOnly,
            ),
        )
    }

    private val host =
        object : DownloadsHost {
            override fun play(row: DownloadRow, state: DownloadsState) =
                play(row, state.shown, audioOnly = state.tab == DownloadTab.AUDIO)

            override fun shuffle(state: DownloadsState) {
                val rows = state.shown.shuffled()
                play(rows.firstOrNull() ?: return, rows, state.tab == DownloadTab.AUDIO)
            }

            override fun showOptions(
                row: DownloadRow,
                state: DownloadsState,
                onDelete: () -> Unit,
            ) {
                val playing = PlaybackQueue.instance.contents.value.currentId
                val canQueue =
                    playing != row.id &&
                        PlaybackQueue.instance.streams.isNotEmpty() &&
                        PlaybackQueue.instance.isOffline
                val items =
                    desktopDownloadOptions(canQueue).map { option ->
                        option.toSheetItem { run(option, row, state, onDelete) }
                    }
                showSheet(Sheet(row.download.title, items))
            }

            override fun details(download: Download) =
                download.uploadDate?.toMillis()?.let(format::formatDate).orEmpty()

            override fun formatSize(bytes: Long) = formatFileSize(bytes)
        }

    private fun run(
        option: DownloadOption,
        row: DownloadRow,
        state: DownloadsState,
        onDelete: () -> Unit,
    ) {
        val stream = row.download.toStreamItem()
        when (option) {
            DownloadOption.GO_TO_VIDEO -> play(row, state.shown)
            DownloadOption.SHARE ->
                platform.outside.copy("https://www.youtube.com/watch?v=${row.id}")
            DownloadOption.DELETE -> onDelete()
            DownloadOption.PLAY_NEXT -> PlaybackQueue.instance.addAsNext(stream)
            DownloadOption.ADD_TO_QUEUE -> PlaybackQueue.instance.add(listOf(stream))
            DownloadOption.PLAY_ON_BACKGROUND,
            DownloadOption.EXPORT -> Unit
        }
    }
}

/** Shared options minus Android-only EXPORT / PLAY_ON_BACKGROUND. */
internal fun desktopDownloadOptions(canQueue: Boolean): List<DownloadOption> =
    downloadOptions(isOnline = true, canQueue = canQueue).filter {
        it != DownloadOption.EXPORT && it != DownloadOption.PLAY_ON_BACKGROUND
    }

/** Downloads play/shuffle/GO_TO_VIDEO always prefer on-disk files (no silent network fallback). */
internal fun downloadPlayRequest(
    videoId: String,
    ownerChannelId: String? = null,
    audioOnly: Boolean = false,
) =
    PlayRequest(
        videoId = videoId,
        ownerChannelId = ownerChannelId,
        keepQueue = true,
        audioOnly = audioOnly,
        preferOffline = true,
    )

private const val SizeUnitBits = 10
private const val SizeUnitBase = 10.0

internal fun formatFileSize(bytes: Long): String =
    log2(if (bytes != 0L) bytes.toDouble() else 1.0).toInt().div(SizeUnitBits).let { unit ->
        val precision =
            when (unit) {
                0 -> 0
                1 -> 1
                else -> 2
            }
        val prefix = arrayOf("", "K", "M", "G", "T", "P", "E", "Z", "Y")
        String.format(
            Locale.getDefault(),
            "%.${precision}f ${prefix[unit]}B",
            bytes.toDouble() / 2.0.pow(unit * SizeUnitBase),
        )
    }
