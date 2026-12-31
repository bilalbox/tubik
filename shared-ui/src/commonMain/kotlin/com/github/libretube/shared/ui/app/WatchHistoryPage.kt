package com.github.libretube.shared.ui.app

import androidx.compose.runtime.Composable
import com.github.libretube.domain.DomainRuntime
import com.github.libretube.domain.PlaybackQueue
import com.github.libretube.repo.UserDataRepository
import com.github.libretube.shared.ui.browse.BrowseLayout
import com.github.libretube.shared.ui.browse.toSheetItem
import com.github.libretube.shared.ui.history.HistoryRow
import com.github.libretube.shared.ui.history.WatchHistoryController
import com.github.libretube.shared.ui.history.WatchHistoryHost
import com.github.libretube.shared.ui.history.WatchHistoryScreen
import com.github.libretube.shared.ui.history.WatchHistorySource
import com.github.libretube.shared.ui.navigation.ScreenAction
import com.github.libretube.shared.ui.resources.Res
import com.github.libretube.shared.ui.resources.clear_history
import com.github.libretube.shared.ui.resources.ic_delete
import com.github.libretube.util.AccessControl
import kotlinx.coroutines.launch

class WatchHistoryPage(env: PageEnv) : BrowsePage(env) {
    private val controller by lazy {
        WatchHistoryController(
            scope,
            WatchHistorySource(
                UserDataRepository.instance,
                AccessControl.instance,
                areDownloaded = {
                    DomainRuntime.databaseProvider().downloadDao().areVideosDownloaded(it)
                },
                clearWatchPositions = {
                    DomainRuntime.databaseProvider().watchPositionDao().deleteAll()
                },
            ),
            platform.settings,
        )
    }

    override val actions: List<ScreenAction>
        get() =
            if (controller.rows.isEmpty()) emptyList()
            else
                listOf(
                    ScreenAction(
                        Res.string.clear_history,
                        Res.drawable.ic_delete,
                        isInMenu = true,
                    ) {
                        controller.confirmsClear = true
                    },
                )

    @Composable
    override fun Screen(layout: BrowseLayout) =
        WatchHistoryScreen(controller, host, layout, gridState = gridState)

    override fun onShown() = controller.onShown()

    private val host =
        object : WatchHistoryHost {
            override fun open(row: HistoryRow) =
                platform.play(PlayRequest(row.videoId, ownerChannelId = row.video.uploaderUrl))

            override fun openChannel(row: HistoryRow) = browse.openChannel(row.video.uploaderUrl)

            override fun showOptions(row: HistoryRow) {
                val actions = platform.actions.video(row.video)
                shownScope.launch {
                    val items =
                        actions.options().map { option ->
                            option.toSheetItem {
                                scope.launch {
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
                PlaybackQueue.instance.replace(rows.asReversed().map { it.video })
                platform.play(PlayRequest(oldest.videoId, keepQueue = true))
            }

            override fun formatDate(epochMillis: Long) = platform.format.formatDate(epochMillis)
        }
}
