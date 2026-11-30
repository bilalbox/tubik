package com.github.libretube.ui.browse

import android.os.Bundle
import android.view.View
import androidx.activity.OnBackPressedCallback
import androidx.activity.result.contract.ActivityResultContracts
import androidx.annotation.OptIn
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.fragment.app.activityViewModels
import androidx.lifecycle.lifecycleScope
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
import com.github.libretube.ui.activities.NoInternetActivity
import com.github.libretube.ui.dialogs.DownloadExportDialog
import com.github.libretube.ui.dialogs.ShareDialog
import com.github.libretube.ui.extensions.setOnBackPressed
import com.github.libretube.ui.models.DownloadsViewModel
import com.github.libretube.util.AccessControl
import com.github.libretube.util.PlayingQueue
import com.github.libretube.util.PlayingQueueMode
import com.github.libretube.util.TextUtils

/** Also shown without an internet connection, in [NoInternetActivity]. */
class DownloadsFragment : ComposeBrowseFragment() {
    private val search: DownloadsViewModel by activityViewModels()
    private var exportedVideoId: String? = null

    private val downloads by lazy {
        AppDownloadController(requireContext().applicationContext, lifecycleScope)
    }

    private val controller by lazy {
        DownloadsController(
            lifecycleScope,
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

    private var backCallback: OnBackPressedCallback? = null

    private val exportFilePicker =
        registerForActivityResult(ActivityResultContracts.CreateDocument("video/mp4")) { uri ->
            val videoId = exportedVideoId
            if (uri == null || videoId == null) return@registerForActivityResult
            DownloadExportDialog()
                .apply {
                    arguments =
                        legacyBundleOf(
                            IntentData.videoId to videoId,
                            IntentData.outputUri to uri.toString(),
                        )
                }
                .show(browseActivity.supportFragmentManager, null)
        }

    @Composable
    override fun Screen(layout: BrowseLayout) {
        val isPlaylistOpen =
            controller.state.tab == DownloadTab.PLAYLIST && controller.state.playlist != null
        LaunchedEffect(isPlaylistOpen) { backCallback?.isEnabled = isPlaylistOpen }
        DownloadsScreen(controller, host, layout, gridState = gridState)
    }

    override fun onShown() = controller.onShown()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        exportedVideoId = savedInstanceState?.getString(IntentData.videoId)
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putString(IntentData.videoId, exportedVideoId)
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        search.searchQuery.observe(viewLifecycleOwner) { controller.search(it.orEmpty()) }
        backCallback = setOnBackPressed { controller.closePlaylist() }.apply { isEnabled = false }
    }

    override fun onStart() {
        super.onStart()
        downloads.start()
    }

    override fun onStop() {
        downloads.stop()
        super.onStop()
    }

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
                    requireContext(),
                    playerData(row.id, state).copy(downloadSortingOrder = state.sort),
                    audioOnlyPlayerRequested = state.tab == DownloadTab.AUDIO,
                )

            override fun shuffle(state: DownloadsState) =
                NavigationHelper.navigateVideo(
                    requireContext(),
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
                    downloadOptions(activity !is NoInternetActivity, canQueue).map { option ->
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
                BackgroundHelper.playOnBackground(requireContext(), playerData)
            DownloadOption.GO_TO_VIDEO ->
                NavigationHelper.navigateVideo(requireContext(), playerData)
            DownloadOption.SHARE -> share(row)
            DownloadOption.DELETE -> onDelete()
            DownloadOption.PLAY_NEXT -> PlayingQueue.addAsNext(stream)
            DownloadOption.ADD_TO_QUEUE -> PlayingQueue.add(stream)
            DownloadOption.EXPORT -> {
                exportedVideoId = row.id
                exportFilePicker.launch(row.download.title)
            }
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
            .show(browseActivity.supportFragmentManager, null)
    }
}
