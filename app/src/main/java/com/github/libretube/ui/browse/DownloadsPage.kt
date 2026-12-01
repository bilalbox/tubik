package com.github.libretube.ui.browse

import androidx.annotation.OptIn
import androidx.compose.runtime.Composable
import androidx.media3.common.util.UnstableApi
import com.github.libretube.constants.IntentData
import com.github.libretube.db.DatabaseHolder
import com.github.libretube.db.obj.Download
import com.github.libretube.enums.ShareObjectType
import com.github.libretube.extensions.formatAsFileSize
import com.github.libretube.extensions.legacyBundleOf
import com.github.libretube.extensions.toID
import com.github.libretube.helpers.BackgroundHelper
import com.github.libretube.helpers.NavigationHelper
import com.github.libretube.helpers.PreferenceHelper
import com.github.libretube.obj.ShareData
import com.github.libretube.parcelable.PlayerData
import com.github.libretube.repo.UserDataRepository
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
import com.github.libretube.shared.ui.downloads.toSheetItem
import com.github.libretube.ui.activities.AbstractPlayerHostActivity
import com.github.libretube.ui.dialogs.ShareDialog
import com.github.libretube.util.AccessControl
import com.github.libretube.util.PlayingQueue
import com.github.libretube.util.PlayingQueueMode
import com.github.libretube.util.TextUtils

/** @param isOffline whether it is shown because there is no internet connection */
class DownloadsPage(
    activity: AbstractPlayerHostActivity,
    private val isOffline: Boolean = false,
) : BrowsePage(activity) {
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

    @Composable
    override fun Screen(layout: BrowseLayout) =
        DownloadsScreen(controller, host, layout, gridState = gridState)

    val isPlaylistOpen: Boolean
        get() = controller.state.tab == DownloadTab.PLAYLIST && controller.state.playlist != null

    fun closePlaylist() = controller.closePlaylist()

    override fun search(query: String) = controller.search(query)

    override fun onShown() {
        controller.onShown()
        downloads.start()
    }

    override fun onHidden() = downloads.stop()

    private fun playerData(videoId: String?, state: DownloadsState) =
        PlayerData(
            videoId = videoId,
            playlistId = state.openPlaylist.takeIf { state.tab == DownloadTab.PLAYLIST },
            downloadTab = state.tab,
            isOffline = true,
        )

    private val host =
        object : DownloadsHost {
            override fun play(row: DownloadRow, state: DownloadsState) =
                NavigationHelper.navigateVideo(
                    activity,
                    playerData(row.id, state).copy(downloadSortingOrder = state.sort),
                    audioOnlyPlayerRequested = state.tab == DownloadTab.AUDIO,
                )

            override fun shuffle(state: DownloadsState) =
                NavigationHelper.navigateVideo(
                    activity,
                    playerData(null, state).copy(shuffle = true),
                    audioOnlyPlayerRequested = state.tab == DownloadTab.AUDIO,
                )

            override fun showOptions(
                row: DownloadRow,
                state: DownloadsState,
                onDelete: () -> Unit,
            ) {
                val playing = PlayingQueue.getCurrent()?.url?.toID()
                val canQueue =
                    playing != row.id &&
                        PlayingQueue.isNotEmpty() &&
                        PlayingQueue.queueMode == PlayingQueueMode.OFFLINE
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
        val playerData = playerData(row.id, state)
        val stream = row.download.toStreamItem()
        when (option) {
            DownloadOption.PLAY_ON_BACKGROUND ->
                BackgroundHelper.playOnBackground(activity, playerData)
            DownloadOption.GO_TO_VIDEO -> NavigationHelper.navigateVideo(activity, playerData)
            DownloadOption.SHARE -> share(row)
            DownloadOption.DELETE -> onDelete()
            DownloadOption.PLAY_NEXT -> PlayingQueue.addAsNext(stream)
            DownloadOption.ADD_TO_QUEUE -> PlayingQueue.add(stream)
            DownloadOption.EXPORT -> activity.downloadExport.start(row.id, row.download.title)
        }
    }

    private fun share(row: DownloadRow) {
        val stream = row.download.toStreamItem()
        ShareDialog()
            .apply {
                arguments =
                    legacyBundleOf(
                        IntentData.id to row.id,
                        IntentData.shareObjectType to ShareObjectType.VIDEO,
                        IntentData.shareData to
                            ShareData(title = stream.title, previewImageUrl = stream.thumbnail),
                    )
            }
            .show(activity.supportFragmentManager, null)
    }
}
