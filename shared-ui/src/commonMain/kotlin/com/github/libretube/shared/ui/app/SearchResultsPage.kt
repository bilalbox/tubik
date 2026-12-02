package com.github.libretube.shared.ui.app

import androidx.compose.runtime.Composable
import com.github.libretube.api.MediaServiceRepository
import com.github.libretube.api.obj.ContentItem
import com.github.libretube.constants.YouTubeUrls
import com.github.libretube.domain.DomainRuntime
import com.github.libretube.repo.UserDataRepository
import com.github.libretube.shared.ui.browse.BrowseLayout
import com.github.libretube.shared.ui.channel.SubscribeController
import com.github.libretube.shared.ui.pin.ParentPinController
import com.github.libretube.shared.ui.pin.ParentPinDialog
import com.github.libretube.shared.ui.search.SearchResultsController
import com.github.libretube.shared.ui.search.SearchResultsHost
import com.github.libretube.shared.ui.search.SearchResultsScreen
import com.github.libretube.shared.ui.search.SearchRow
import com.github.libretube.shared.ui.search.SearchSource
import com.github.libretube.util.AccessControl
import kotlinx.coroutines.launch

class SearchResultsPage(env: PageEnv, query: String) : BrowsePage(env) {
    private val pin by lazy { ParentPinController(AccessControl.instance) }
    private val subscribe by lazy {
        SubscribeController(scope, AccessControl.instance, pin, FeedSubscriptionStore)
    }

    /** Where videos start if the search was for a link with a time in it. */
    private val timestamp by lazy { platform.text.startSecondsOfLink(query) }

    private val controller by lazy {
        SearchResultsController(
            scope,
            SearchSource(
                { MediaServiceRepository.instance },
                UserDataRepository.instance,
                AccessControl.instance,
                areDownloaded = {
                    DomainRuntime.databaseProvider().downloadDao().areVideosDownloaded(it)
                },
            ),
            // a link to a video is searched for by its ID
            platform.text.videoIdFromLink(query)?.let {
                "${YouTubeUrls.YOUTUBE_FRONTEND_URL}/watch?v=$it"
            } ?: query,
        )
    }

    @Composable
    override fun Screen(layout: BrowseLayout) {
        SearchResultsScreen(controller, subscribe, host, layout, gridState = gridState)
        ParentPinDialog(pin)
    }

    override fun onShown() {
        controller.onShown()
        subscribe.onShown()
    }

    private val host =
        object : SearchResultsHost {
            override fun open(row: SearchRow) = openItem(row.item, timestamp)

            override fun openChannel(item: ContentItem) = browse.openChannel(item.uploaderUrl)

            override fun showOptions(row: SearchRow) {
                shownScope.launch {
                    val item = row.item
                    val isSubscribed = subscribe.isSubscribed(row.id) == true
                    val items = itemOptions(item, isSubscribed, controller::onWatchedChanged)
                    showSheet(Sheet(item.title ?: item.name.orEmpty(), items))
                }
            }

            override fun search(query: String) = browse.search.search(query)

            override fun details(item: ContentItem) =
                platform.text.viewsAndAge(item.views, item.uploaded)

            override fun formatCount(count: Long) = platform.format.formatCount(count)
        }
}
