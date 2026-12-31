package com.github.libretube.shared.ui.app

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import com.github.libretube.api.SubscriptionHelper
import com.github.libretube.api.obj.StreamItem
import com.github.libretube.db.obj.SubscriptionGroup
import com.github.libretube.domain.PlaybackQueue
import com.github.libretube.domain.settings.AppSettings
import com.github.libretube.extensions.toID
import com.github.libretube.repo.FeedRefresh
import com.github.libretube.repo.RoomWatchStateStore
import com.github.libretube.repo.UserDataRepository
import com.github.libretube.repo.shouldFetchFeedOnOpen
import com.github.libretube.shared.ui.browse.BrowseLayout
import com.github.libretube.shared.ui.browse.toSheetItem
import com.github.libretube.shared.ui.channel.ChannelInfo
import com.github.libretube.shared.ui.channel.ChannelRules
import com.github.libretube.shared.ui.channel.SubscribeController
import com.github.libretube.shared.ui.feed.FeedController
import com.github.libretube.shared.ui.feed.FeedGroups
import com.github.libretube.shared.ui.feed.FeedHost
import com.github.libretube.shared.ui.feed.FeedLoading
import com.github.libretube.shared.ui.feed.FeedScreen
import com.github.libretube.shared.ui.feed.FeedSource
import com.github.libretube.shared.ui.feed.VideoLabelKind
import com.github.libretube.shared.ui.groups.ChannelGroupsSheet
import com.github.libretube.shared.ui.groups.GroupEdit
import com.github.libretube.shared.ui.groups.toEdit
import com.github.libretube.shared.ui.navigation.ScreenAction
import com.github.libretube.shared.ui.pin.ParentPinController
import com.github.libretube.shared.ui.pin.ParentPinDialog
import com.github.libretube.shared.ui.resources.Res
import com.github.libretube.shared.ui.resources.channels
import com.github.libretube.shared.ui.resources.ic_filter_sort
import com.github.libretube.shared.ui.resources.ic_person
import com.github.libretube.shared.ui.resources.tooltip_filter
import com.github.libretube.shared.ui.subscriptions.SubscriptionListController
import com.github.libretube.shared.ui.subscriptions.SubscriptionListHost
import com.github.libretube.shared.ui.subscriptions.SubscriptionListSheet
import com.github.libretube.shared.ui.subscriptions.protectedChannelItems
import com.github.libretube.util.AccessControl
import com.github.libretube.util.ChannelSettingSet
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch

class SubscriptionsPage(env: PageEnv) : BrowsePage(env) {
    private val feed = env.feed
    private var loading by mutableStateOf(FeedLoading())

    private val controller by lazy {
        FeedController(
            scope,
            FeedSource(UserDataRepository.instance, AccessControl.instance, RoomWatchStateStore),
            platform.settings,
        )
    }

    private val pin by lazy { ParentPinController(AccessControl.instance) }
    private val subscribe by lazy {
        SubscribeController(scope, AccessControl.instance, pin, FeedSubscriptionStore)
    }
    private val rules by lazy {
        ChannelRules(
            scope,
            AccessControl.instance,
            pin,
            ChannelSettingSet.mutedNotifications,
        ) {
            AppSettings.Notifications.read(platform.settings)
        }
    }
    private val list by lazy {
        SubscriptionListController(scope) { SubscriptionHelper.getSubscriptions() }
    }
    private var showsFilters by mutableStateOf(false)
    private var showsList by mutableStateOf(false)
    private var showsGroups by mutableStateOf(false)
    private var editedGroup by mutableStateOf<GroupEdit?>(null)

    override val actions: List<ScreenAction>
        get() =
            listOfNotNull(
                ScreenAction(Res.string.channels, Res.drawable.ic_person) {
                    list.open(controller.groups, controller.choices.group)
                    showsList = true
                },
                // they don't apply to Episodes
                ScreenAction(Res.string.tooltip_filter, Res.drawable.ic_filter_sort) {
                        showsFilters = true
                    }
                    .takeIf { !controller.choices.episodes },
            )

    @Composable
    override fun Screen(layout: BrowseLayout) {
        FeedScreen(
            controller,
            loading,
            host,
            layout,
            onHideFilters = { showsFilters = false }.takeIf { showsFilters },
            gridState = gridState,
        )
        if (showsList) {
            SubscriptionListSheet(
                list,
                subscribe,
                rules,
                listHost,
                layout.images,
                { showsList = false },
            )
        }
        val edit = editedGroup
        if (showsGroups || edit != null) {
            val close = {
                showsGroups = false
                editedGroup = null
            }
            ChannelGroupsSheet(groups, list.state.subscriptions, close, initialEdit = edit)
        }
        // last, so that it is above the sheets
        ParentPinDialog(pin)
    }

    /** Also called after something outside this screen changed whether a video was watched. */
    override fun onShown() {
        controller.onShown()
        subscribe.onShown()
        rules.onShown()
    }

    override fun onOpened(owner: LifecycleOwner) {
        loading = FeedLoading()
        showsFilters = false
        showsList = false
        showsGroups = false
        editedGroup = null
        observeFeed(owner)
        owner.lifecycleScope.launch { loadGroups() }

        val subscriptionsChanged = feed.hasPendingSubscriptionChanges()
        if (feed.subscriptions.value == null || subscriptionsChanged) {
            feed.fetchSubscriptions(::serverError)
        }
        val needsRefresh = feed.needsSubscriptionRefresh()
        val isFetching = feed.isFeedFetchInFlight && !needsRefresh
        if (!isFetching && shouldFetchFeedOnOpen(feed.videoFeed.value, needsRefresh)) {
            feed.fetchFeed(FeedRefresh.Automatically, ::serverError)
        }
        updateLoading()
        owner.lifecycleScope.launch {
            owner.repeatOnLifecycle(Lifecycle.State.STARTED) {
                SubscriptionHelper.subscriptionsRevision.collect { revision ->
                    if (revision != 0L && feed.needsSubscriptionRefresh(revision)) {
                        feed.fetchSubscriptions(::serverError)
                        feed.fetchFeed(FeedRefresh.Automatically, ::serverError)
                        updateLoading()
                    }
                }
            }
        }
    }

    @Suppress("UnusedParameter") // the platform logs it
    private fun serverError(error: Throwable) = platform.outside.notify(Notice.SERVER_ERROR)

    /** Like observing LiveData: each value once, and only while the screen is shown. */
    private fun <T> LifecycleOwner.observe(flow: StateFlow<T>, onValue: (T) -> Unit) {
        var last: Any? = Unset
        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                flow.collect {
                    if (it !== last) {
                        last = it
                        onValue(it)
                    }
                }
            }
        }
    }

    private fun observeFeed(owner: LifecycleOwner) {
        owner.observe(feed.videoFeed) { feed ->
            if (feed == null) return@observe
            val settings = platform.settings
            // where the user had got to, before this feed counts as seen
            controller.onFeed(feed, settings.lastFeedTime(seenByUser = true))
            feed
                .firstOrNull { !it.isUpcoming }
                ?.let { settings.updateLastFeedTime(it.uploaded, seenByUser = true) }
            loading = loading.copy(isRefreshing = false)
            updateLoading()
        }
        owner.observe(feed.feedError) { hasError ->
            loading = loading.copy(hasFailed = hasError)
            if (hasError) loading = loading.copy(isLoading = false, isRefreshing = false)
        }
        owner.observe(feed.feedProgress) {
            loading = loading.copy(progress = it)
            updateLoading()
        }
        owner.observe(feed.groups) {
            if (it == null) return@observe
            controller.onGroups(FeedGroups(it))
            list.onGroups(FeedGroups(it))
        }
    }

    private fun updateLoading() {
        loading = loading.copy(isLoading = feed.isFeedFetchInFlight)
    }

    private suspend fun loadGroups() {
        runCatching { UserDataRepository.instance.getSubscriptionGroups() }
            .onSuccess { feed.groups.value = it }
            .onFailure {
                if (it is CancellationException) throw it
                platform.outside.notify(it.message.orEmpty())
            }
    }

    private val listHost =
        object : SubscriptionListHost {
            override fun openChannel(channel: ChannelInfo) {
                showsList = false
                browse.openChannel(channel.id)
            }

            override fun showOptions(channel: ChannelInfo) {
                val ref = ChannelRef(channel.id, channel.name, channel.avatarUrl)
                val isSubscribed = subscribe.isSubscribed(channel.id) == true
                val protected =
                    protectedChannelItems(channel, subscribe, rules, ::showMusicRemovalChanged)
                showSheet(Sheet(channel.name, channelItems(ref, isSubscribed) + protected))
            }

            override fun editGroup(group: SubscriptionGroup) {
                groups.load()
                editedGroup = group.toEdit()
            }
        }

    private val host =
        object : FeedHost {
            override fun open(item: StreamItem) = play(item, audioOnly = false)

            override fun listen(item: StreamItem) = play(item, audioOnly = true)

            override fun openChannel(item: StreamItem) = browse.openChannel(item.uploaderUrl)

            override fun showOptions(item: StreamItem) {
                val actions = platform.actions.video(item)
                shownScope.launch {
                    val items =
                        actions.options().map { option ->
                            option.toSheetItem {
                                scope.launch {
                                    if (actions.run(option) != null) controller.onShown()
                                }
                            }
                        }
                    showSheet(Sheet(item.title.orEmpty(), items))
                }
            }

            override fun editGroups() {
                list.open(controller.groups, FeedGroups.ALL)
                groups.load()
                showsGroups = true
            }

            override fun playGroup(group: Int) {
                shownScope.launch {
                    val streams = controller.queueOf(group)
                    val first = streams.firstOrNull() ?: return@launch
                    PlaybackQueue.instance.replace(streams)
                    val id = first.url?.toID() ?: return@launch
                    platform.play(
                        PlayRequest(id, ownerChannelId = first.uploaderUrl, keepQueue = true),
                    )
                }
            }

            override fun refresh() {
                loading = loading.copy(isRefreshing = true)
                feed.fetchFeed(
                    controller.groups.refreshOf(
                        controller.choices.group,
                        feed.subscriptions.value,
                    ),
                    ::serverError,
                )
                updateLoading()
            }

            override fun details(item: StreamItem) =
                platform.text.viewsAndAge(item.views ?: -1, item.uploaded, item.uploaderName)

            override suspend fun label(videoId: String): VideoLabelKind? =
                platform.videoLabel(videoId)
        }
}

private object Unset
