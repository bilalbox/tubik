package com.github.libretube.ui.browse

import android.os.Bundle
import android.view.View
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.fragment.app.activityViewModels
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import com.github.libretube.api.SponsorBlockLabelHelper
import com.github.libretube.api.SubscriptionHelper
import com.github.libretube.api.obj.StreamItem
import com.github.libretube.extensions.toID
import com.github.libretube.extensions.toastFromMainDispatcher
import com.github.libretube.helpers.NavigationHelper
import com.github.libretube.helpers.PreferenceHelper
import com.github.libretube.parcelable.PlayerData
import com.github.libretube.repo.FeedRefresh
import com.github.libretube.repo.RoomWatchStateStore
import com.github.libretube.repo.UserDataRepository
import com.github.libretube.repo.shouldFetchFeedOnOpen
import com.github.libretube.shared.ui.browse.BrowseLayout
import com.github.libretube.shared.ui.browse.toSheetItem
import com.github.libretube.shared.ui.feed.FeedController
import com.github.libretube.shared.ui.feed.FeedGroups
import com.github.libretube.shared.ui.feed.FeedHost
import com.github.libretube.shared.ui.feed.FeedLoading
import com.github.libretube.shared.ui.feed.FeedScreen
import com.github.libretube.shared.ui.feed.FeedSource
import com.github.libretube.shared.ui.feed.VideoLabelKind
import com.github.libretube.ui.models.SubscriptionsViewModel
import com.github.libretube.ui.sheets.ChannelGroupsSheet
import com.github.libretube.ui.sheets.SubscriptionsBottomSheet
import com.github.libretube.ui.sheets.VideoActions
import com.github.libretube.util.AccessControl
import com.github.libretube.util.PlayingQueue
import com.github.libretube.util.TextUtils
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

class SubscriptionsFragment : ComposeBrowseFragment() {
    private val viewModel: SubscriptionsViewModel by activityViewModels()
    private var loading by mutableStateOf(FeedLoading())

    private val controller by lazy {
        FeedController(
            lifecycleScope,
            FeedSource(UserDataRepository.instance, AccessControl.instance, RoomWatchStateStore),
            PreferenceHelper.settingsStore,
        )
    }

    @Composable
    override fun Screen(layout: BrowseLayout) =
        FeedScreen(controller, loading, host, layout, gridState = gridState)

    /** Also called after something outside this screen changed whether a video was watched. */
    public override fun onShown() = controller.onShown()

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        loading = FeedLoading()
        observeFeed()
        loadGroups()

        val subscriptionsChanged = viewModel.hasPendingSubscriptionChanges()
        if (viewModel.subscriptions.value == null || subscriptionsChanged) {
            viewModel.fetchSubscriptions(requireContext())
        }
        val needsRefresh = viewModel.needsSubscriptionRefresh()
        val isFetching = viewModel.isFeedFetchInFlight && !needsRefresh
        if (!isFetching && shouldFetchFeedOnOpen(viewModel.videoFeed.value, needsRefresh)) {
            viewModel.fetchFeed(requireContext(), FeedRefresh.Automatically)
        }
        updateLoading()

        viewLifecycleOwner.lifecycleScope.launch {
            viewLifecycleOwner.repeatOnLifecycle(Lifecycle.State.STARTED) {
                SubscriptionHelper.subscriptionsRevision.collect { revision ->
                    if (revision != 0L && viewModel.needsSubscriptionRefresh(revision)) {
                        viewModel.fetchSubscriptions(requireContext())
                        viewModel.fetchFeed(requireContext(), FeedRefresh.Automatically)
                        updateLoading()
                    }
                }
            }
        }
    }

    private fun observeFeed() {
        viewModel.videoFeed.observe(viewLifecycleOwner) { feed ->
            if (feed == null) return@observe
            // where the user had got to, before this feed counts as seen
            controller.onFeed(feed, PreferenceHelper.getLastCheckedFeedTime(seenByUser = true))
            feed
                .firstOrNull { !it.isUpcoming }
                ?.let { PreferenceHelper.updateLastFeedWatchedTime(it.uploaded, true) }
            loading = loading.copy(isRefreshing = false)
            updateLoading()
        }
        viewModel.feedError.observe(viewLifecycleOwner) { hasError ->
            loading = loading.copy(hasFailed = hasError)
            if (hasError) loading = loading.copy(isLoading = false, isRefreshing = false)
        }
        viewModel.feedProgress.observe(viewLifecycleOwner) {
            loading = loading.copy(progress = it)
            updateLoading()
        }
        viewModel.groups.observe(viewLifecycleOwner) { controller.onGroups(FeedGroups(it)) }
    }

    private fun updateLoading() {
        loading = loading.copy(isLoading = viewModel.isFeedFetchInFlight)
    }

    private fun loadGroups() {
        val context = requireContext().applicationContext
        viewLifecycleOwner.lifecycleScope.launch {
            runCatching { UserDataRepository.instance.getSubscriptionGroups() }
                .onSuccess { viewModel.groups.value = it }
                .onFailure {
                    if (it is CancellationException) throw it
                    context.toastFromMainDispatcher(it.message.orEmpty())
                }
        }
    }

    private val host =
        object : FeedHost {
            override fun open(item: StreamItem) = play(item, audioOnly = false)

            override fun listen(item: StreamItem) = play(item, audioOnly = true)

            private fun play(item: StreamItem, audioOnly: Boolean) =
                NavigationHelper.navigateVideo(
                    requireContext(),
                    PlayerData(item.url?.toID()),
                    audioOnlyPlayerRequested = audioOnly,
                    ownerChannelId = item.uploaderUrl,
                )

            override fun openChannel(item: StreamItem) =
                NavigationHelper.navigateChannel(requireContext(), item.uploaderUrl)

            override fun showOptions(item: StreamItem) {
                val actions = VideoActions(browseActivity, item)
                viewLifecycleOwner.lifecycleScope.launch {
                    val items =
                        actions.options().map { option ->
                            option.toSheetItem {
                                lifecycleScope.launch {
                                    if (actions.run(option) != null) controller.onShown()
                                }
                            }
                        }
                    showSheet(Sheet(item.title.orEmpty(), items))
                }
            }

            override fun showSubscriptions() = SubscriptionsBottomSheet().show(childFragmentManager)

            override fun editGroups() = ChannelGroupsSheet().show(childFragmentManager, null)

            override fun playGroup(group: Int) {
                viewLifecycleOwner.lifecycleScope.launch {
                    val streams = controller.queueOf(group)
                    val first = streams.firstOrNull() ?: return@launch
                    PlayingQueue.setStreams(streams)
                    NavigationHelper.navigateVideo(
                        requireContext(),
                        PlayerData(videoId = first.url, keepQueue = true),
                        ownerChannelId = first.uploaderUrl,
                    )
                }
            }

            override fun refresh() {
                loading = loading.copy(isRefreshing = true)
                viewModel.fetchFeed(
                    requireContext(),
                    controller.groups.refreshOf(
                        controller.choices.group,
                        viewModel.subscriptions.value,
                    ),
                )
                updateLoading()
            }

            override fun details(item: StreamItem) =
                TextUtils.formatViewsString(
                    requireContext(),
                    item.views ?: -1,
                    item.uploaded,
                    item.uploaderName,
                )

            override suspend fun label(videoId: String): VideoLabelKind? =
                when (
                    SponsorBlockLabelHelper.getVideoLabels(videoId)
                        ?.segments
                        ?.firstOrNull()
                        ?.category
                ) {
                    "sponsor" -> VideoLabelKind.SPONSOR
                    "selfpromo" -> VideoLabelKind.SELF_PROMOTION
                    "exclusive_access" -> VideoLabelKind.EXCLUSIVE_ACCESS
                    else -> null
                }
        }
}
