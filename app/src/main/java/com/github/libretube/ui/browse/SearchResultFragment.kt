package com.github.libretube.ui.browse

import android.os.Bundle
import android.view.View
import androidx.compose.runtime.Composable
import androidx.core.net.toUri
import androidx.lifecycle.lifecycleScope
import androidx.navigation.fragment.findNavController
import androidx.navigation.fragment.navArgs
import com.github.libretube.R
import com.github.libretube.api.MediaServiceRepository
import com.github.libretube.api.obj.ContentItem
import com.github.libretube.constants.YouTubeUrls
import com.github.libretube.db.DatabaseHolder
import com.github.libretube.extensions.formatShort
import com.github.libretube.helpers.NavigationHelper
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
import com.github.libretube.ui.activities.MainActivity
import com.github.libretube.ui.extensions.setOnBackPressed
import com.github.libretube.util.AccessControl
import com.github.libretube.util.TextUtils
import com.github.libretube.util.TextUtils.toTimeInSeconds
import kotlinx.coroutines.launch
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull

class SearchResultFragment : ComposeBrowseFragment() {
    private val args by navArgs<SearchResultFragmentArgs>()
    private val pin by lazy { ParentPinController(AccessControl.instance) }
    private val subscribe by lazy {
        SubscribeController(lifecycleScope, AccessControl.instance, pin, AppSubscriptionStore)
    }

    /** Where videos start if the search was for a link with a time in it. */
    private val timestamp by lazy {
        args.query.toHttpUrlOrNull()?.queryParameter("t")?.toTimeInSeconds() ?: 0L
    }

    private val controller by lazy {
        SearchResultsController(
            lifecycleScope,
            SearchSource(
                { MediaServiceRepository.instance },
                UserDataRepository.instance,
                AccessControl.instance,
                areDownloaded = { DatabaseHolder.Database.downloadDao().areVideosDownloaded(it) },
            ),
            // a link to a video is searched for by its ID
            TextUtils.getVideoIdFromUri(args.query.toUri())?.let {
                "${YouTubeUrls.YOUTUBE_FRONTEND_URL}/watch?v=$it"
            } ?: args.query,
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

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        // fixes a bug that the search query will stay the old one when searching for multiple
        // different queries in a row and navigating to the previous ones through back presses
        (activity as? MainActivity)?.setQuerySilent(args.query)

        setOnBackPressed {
            val navController = findNavController()
            val popInclusively = navController.graph.startDestinationId != R.id.searchFragment
            navController.popBackStack(R.id.searchFragment, popInclusively) ||
                navController.popBackStack()
        }
    }

    private val host =
        object : SearchResultsHost {
            override fun open(row: SearchRow) = openItem(row.item, timestamp)

            override fun openChannel(item: ContentItem) =
                NavigationHelper.navigateChannel(requireContext(), item.uploaderUrl)

            override fun showOptions(row: SearchRow) {
                viewLifecycleOwner.lifecycleScope.launch {
                    val item = row.item
                    val isSubscribed = subscribe.isSubscribed(row.id) == true
                    val items = itemOptions(item, isSubscribed, controller::onWatchedChanged)
                    showSheet(Sheet(item.title ?: item.name.orEmpty(), items))
                }
            }

            override fun search(query: String) {
                (activity as? MainActivity)?.setQuery(query, true)
            }

            override fun details(item: ContentItem) =
                TextUtils.formatViewsString(requireContext(), item.views, item.uploaded)

            override fun formatCount(count: Long) = count.formatShort()
        }
}
