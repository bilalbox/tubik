package com.github.libretube.ui.browse

import androidx.compose.runtime.Composable
import androidx.lifecycle.lifecycleScope
import com.github.libretube.db.DatabaseHolder
import com.github.libretube.extensions.toLocalDate
import com.github.libretube.helpers.NavigationHelper
import com.github.libretube.helpers.PreferenceHelper
import com.github.libretube.parcelable.PlayerData
import com.github.libretube.repo.UserDataRepository
import com.github.libretube.shared.ui.browse.BrowseLayout
import com.github.libretube.shared.ui.browse.toSheetItem
import com.github.libretube.shared.ui.history.HistoryRow
import com.github.libretube.shared.ui.history.WatchHistoryController
import com.github.libretube.shared.ui.history.WatchHistoryHost
import com.github.libretube.shared.ui.history.WatchHistoryScreen
import com.github.libretube.shared.ui.history.WatchHistorySource
import com.github.libretube.ui.sheets.VideoActions
import com.github.libretube.util.AccessControl
import com.github.libretube.util.PlayingQueue
import com.github.libretube.util.TextUtils
import kotlinx.coroutines.launch

class WatchHistoryFragment : ComposeBrowseFragment() {
    private val controller by lazy {
        WatchHistoryController(
            lifecycleScope,
            WatchHistorySource(
                UserDataRepository.instance,
                AccessControl.instance,
                areDownloaded = { DatabaseHolder.Database.downloadDao().areVideosDownloaded(it) },
                clearWatchPositions = { DatabaseHolder.Database.watchPositionDao().deleteAll() },
            ),
            PreferenceHelper.settingsStore,
        )
    }

    @Composable
    override fun Screen(layout: BrowseLayout) =
        WatchHistoryScreen(controller, host, layout, gridState = gridState)

    override fun onShown() = controller.onShown()

    private val host =
        object : WatchHistoryHost {
            override fun open(row: HistoryRow) =
                NavigationHelper.navigateVideo(
                    requireContext(),
                    PlayerData(row.videoId),
                    ownerChannelId = row.video.uploaderUrl,
                )

            override fun openChannel(row: HistoryRow) =
                NavigationHelper.navigateChannel(requireContext(), row.video.uploaderUrl)

            override fun showOptions(row: HistoryRow) {
                val actions = VideoActions(browseActivity, row.video)
                viewLifecycleOwner.lifecycleScope.launch {
                    val items =
                        actions.options().map { option ->
                            option.toSheetItem {
                                lifecycleScope.launch {
                                    actions.run(option)?.let {
                                        controller.onWatchedChanged(row.videoId, it)
                                    }
                                }
                            }
                        }
                    showSheet(Sheet(row.video.title.orEmpty(), items))
                }
            }

            override fun playAll(rows: List<HistoryRow>) {
                val oldest = rows.lastOrNull() ?: return
                PlayingQueue.add(*rows.reversed().map { it.video }.toTypedArray())
                NavigationHelper.navigateVideo(
                    requireContext(),
                    PlayerData(oldest.videoId, keepQueue = true),
                )
            }

            override fun formatDate(epochMillis: Long) =
                TextUtils.localizeDate(epochMillis.toLocalDate())
        }
}
