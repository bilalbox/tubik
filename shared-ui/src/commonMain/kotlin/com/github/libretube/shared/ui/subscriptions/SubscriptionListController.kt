package com.github.libretube.shared.ui.subscriptions

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.github.libretube.api.obj.Subscription
import com.github.libretube.db.obj.SubscriptionGroup
import com.github.libretube.extensions.toID
import com.github.libretube.shared.ui.browse.online
import com.github.libretube.shared.ui.channel.ChannelInfo
import com.github.libretube.shared.ui.feed.FeedGroups
import com.github.libretube.shared.ui.library.attempt
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch

/** @property group an index, or one of [FeedGroups.ALL] and [FeedGroups.UNGROUPED] */
data class SubscriptionListState(
    val subscriptions: List<Subscription> = emptyList(),
    val groups: FeedGroups = FeedGroups(),
    val group: Int = FeedGroups.ALL,
    val query: String = "",
    val isLoading: Boolean = true,
    val hasFailed: Boolean = false,
) {
    val selectedGroup: SubscriptionGroup?
        get() = groups.groups.getOrNull(group)

    val shown: List<Subscription>
        get() = inGroup(group).filter { it.name.contains(query.trim(), ignoreCase = true) }

    fun inGroup(group: Int): List<Subscription> =
        when (group) {
            FeedGroups.ALL -> subscriptions
            FeedGroups.UNGROUPED ->
                subscriptions.filter { subscription ->
                    groups.groups.none { subscription.url.toID() in it.channels }
                }
            else -> {
                val channels = groups.groups.getOrNull(group)?.channels.orEmpty()
                subscriptions.filter { it.url.toID() in channels }
            }
        }
}

/**
 * The list of subscriptions. A channel that is unsubscribed from stays in it until the list is
 * opened again, so that this can be undone.
 */
class SubscriptionListController(
    private val scope: CoroutineScope,
    private val subscriptions: suspend () -> List<Subscription>,
) {
    var state by mutableStateOf(SubscriptionListState())
        private set

    fun open(groups: FeedGroups, group: Int) {
        state = SubscriptionListState(groups = groups, group = groups.valid(group))
        load()
    }

    fun load() {
        state = state.copy(isLoading = true, hasFailed = false)
        scope.launch {
            val loaded = attempt { online { subscriptions() } }
            state =
                state.copy(
                    subscriptions = loaded ?: state.subscriptions,
                    isLoading = false,
                    hasFailed = loaded == null,
                )
        }
    }

    fun onGroups(groups: FeedGroups) {
        state = state.copy(groups = groups, group = groups.valid(state.group))
    }

    fun select(group: Int) {
        state = state.copy(group = group)
    }

    fun search(query: String) {
        state = state.copy(query = query)
    }
}

internal fun Subscription.toChannelInfo() = ChannelInfo(url.toID(), name, avatar, verified)
