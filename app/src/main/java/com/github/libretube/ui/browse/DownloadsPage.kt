package com.github.libretube.ui.browse

import androidx.annotation.OptIn
import androidx.compose.runtime.Composable
import androidx.media3.common.util.UnstableApi
import com.github.libretube.db.DatabaseHolder
import com.github.libretube.db.obj.Download
import com.github.libretube.domain.PlaybackQueue
import com.github.libretube.enums.ShareObjectType
import com.github.libretube.extensions.formatAsFileSize
import com.github.libretube.helpers.BackgroundHelper
import com.github.libretube.helpers.NavigationHelper
import com.github.libretube.helpers.PreferenceHelper
import com.github.libretube.parcelable.PlayerData
import com.github.libretube.repo.UserDataRepository
import com.github.libretube.shared.ui.app.BrowsePage
import com.github.libretube.shared.ui.app.PageEnv
import com.github.libretube.shared.ui.app.ShowsPlaylist
import com.github.libretube.shared.ui.browse.BrowseLayout
import com.github.libretube.shared.ui.dialogs.ShareTarget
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
import com.github.libretube.ui.activities.AbstractPlayerHostActivity
import com.github.libretube.ui.base.ActivityDialog
import com.github.libretube.util.AccessControl
import com.github.libretube.util.TextUtils

/** @param isOffline whether it is shown because there is no internet connection */
class DownloadsPage(
    env: PageEnv,
    private val activity: AbstractPlayerHostActivity,
    private val isOffline: Boolean = false,
) : BrowsePage(env), ShowsPlaylist {
    private val downloads by lazy {
        AppDownloadController(activity.applicationContext, scope)
    }

    private val controller by lazy {
        DownloadsController(
            scope,
            DownloadsSource(
                { DatabaseHolder.Database.downloadDao() },
                UserDataRepository.instance,
                AccessControl.instance,
                downloads,
            ),
            downloads,
            PreferenceHelper.settingsStore,
        )
    }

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
    private fun queued(videoId: String, rows: List<DownloadRow>): PlayerData {
        PlaybackQueue.instance.replace(rows.map { it.download.toStreamItem() })
        return PlayerData(videoId, isOffline = true, keepQueue = true)
    }

    private val host =
        object : DownloadsHost {
            override fun play(row: DownloadRow, state: DownloadsState) =
                NavigationHelper.navigateVideo(
                    activity,
                    queued(row.id, state.shown),
                    audioOnlyPlayerRequested = state.tab == DownloadTab.AUDIO,
                )

            override fun shuffle(state: DownloadsState) {
                val rows = state.shown.shuffled()
                NavigationHelper.navigateVideo(
                    activity,
                    queued(rows.firstOrNull()?.id ?: return, rows),
                    audioOnlyPlayerRequested = state.tab == DownloadTab.AUDIO,
                )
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
                    downloadOptions(!isOffline, canQueue).map { option ->
                        option.toSheetItem { run(option, row, state, onDelete) }
                    }
                showSheet(Sheet(row.download.title, items))
            }

            override fun details(download: Download) =
                download.uploadDate?.let { TextUtils.localizeDate(it) }.orEmpty()

            override fun formatSize(bytes: Long) = bytes.formatAsFileSize()
        }

    @OptIn(UnstableApi::class)
    private fun run(
        option: DownloadOption,
        row: DownloadRow,
        state: DownloadsState,
        onDelete: () -> Unit,
    ) {
        val stream = row.download.toStreamItem()
        when (option) {
            DownloadOption.PLAY_ON_BACKGROUND ->
                BackgroundHelper.playOnBackground(activity, queued(row.id, state.shown))
            DownloadOption.GO_TO_VIDEO ->
                NavigationHelper.navigateVideo(activity, queued(row.id, state.shown))
            DownloadOption.SHARE -> share(row)
            DownloadOption.DELETE -> onDelete()
            DownloadOption.PLAY_NEXT -> PlaybackQueue.instance.addAsNext(stream)
            DownloadOption.ADD_TO_QUEUE -> PlaybackQueue.instance.add(listOf(stream))
            DownloadOption.EXPORT -> activity.downloadExport.start(row.id, row.download.title)
        }
    }

    private fun share(row: DownloadRow) {
        val stream = row.download.toStreamItem()
        activity.dialogs.show(
            ActivityDialog.Share(
                ShareTarget(ShareObjectType.VIDEO, row.id),
                stream.title,
                stream.thumbnail,
            ),
        )
    }
}
