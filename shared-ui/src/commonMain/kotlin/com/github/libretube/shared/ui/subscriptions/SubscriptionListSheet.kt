package com.github.libretube.shared.ui.subscriptions

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.github.libretube.api.obj.Subscription
import com.github.libretube.db.obj.SubscriptionGroup
import com.github.libretube.shared.ui.browse.Avatar
import com.github.libretube.shared.ui.browse.MediaImages
import com.github.libretube.shared.ui.channel.ChannelInfo
import com.github.libretube.shared.ui.channel.ChannelRules
import com.github.libretube.shared.ui.channel.MusicRemovalButton
import com.github.libretube.shared.ui.channel.NotificationButton
import com.github.libretube.shared.ui.channel.SubscribeButton
import com.github.libretube.shared.ui.channel.SubscribeController
import com.github.libretube.shared.ui.channel.UndoUnsubscribe
import com.github.libretube.shared.ui.feed.FeedGroups
import com.github.libretube.shared.ui.resources.Res
import com.github.libretube.shared.ui.resources.emptyList
import com.github.libretube.shared.ui.resources.ic_edit
import com.github.libretube.shared.ui.resources.retry
import com.github.libretube.shared.ui.resources.search_hint
import com.github.libretube.shared.ui.resources.subscriptions
import com.github.libretube.shared.ui.resources.tooltip_edit_groups
import com.github.libretube.shared.ui.resources.ungrouped_channels
import com.github.libretube.shared.ui.resources.unknown_error
import org.jetbrains.compose.resources.painterResource
import org.jetbrains.compose.resources.stringResource

private const val LargeFontScale = 1.3f

/** Where the list of subscriptions leads to. */
interface SubscriptionListHost {
    fun openChannel(channel: ChannelInfo)

    fun showOptions(channel: ChannelInfo)

    fun editGroup(group: SubscriptionGroup)

    fun onMusicRemovalChanged(removesMusic: Boolean)
}

internal class SubscriptionListActions(
    val select: (Int) -> Unit,
    val search: (String) -> Unit,
    val retry: () -> Unit,
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SubscriptionListSheet(
    controller: SubscriptionListController,
    subscribe: SubscribeController,
    rules: ChannelRules,
    host: SubscriptionListHost,
    images: MediaImages?,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
) {
    // the sheet is a window of its own, which would cover a snackbar of the screen
    val snackbar = remember { SnackbarHostState() }
    UndoUnsubscribe(subscribe, snackbar)
    ModalBottomSheet(onDismiss, modifier) {
        Box {
            SubscriptionListContent(
                controller.state,
                subscribe,
                rules,
                host,
                images,
                SubscriptionListActions(controller::select, controller::search, controller::load),
            )
            SnackbarHost(snackbar, Modifier.align(Alignment.BottomCenter))
        }
    }
}

@Composable
internal fun SubscriptionListContent(
    state: SubscriptionListState,
    subscribe: SubscribeController,
    rules: ChannelRules,
    host: SubscriptionListHost,
    images: MediaImages?,
    actions: SubscriptionListActions,
    modifier: Modifier = Modifier,
) {
    Column(modifier.fillMaxWidth()) {
        OutlinedTextField(
            state.query,
            actions.search,
            Modifier.fillMaxWidth().padding(horizontal = 16.dp),
            label = { Text(stringResource(Res.string.search_hint)) },
            singleLine = true,
        )
        Groups(state, host, actions)
        LazyColumn(Modifier.fillMaxWidth()) {
            items(state.shown, key = { it.url }, contentType = { "channel" }) {
                ChannelRow(it, subscribe, rules, host, images)
            }
            if (state.shown.isEmpty() || state.hasFailed) {
                item(key = "end", contentType = "end") { End(state, actions) }
            }
        }
    }
}

@Composable
private fun Groups(
    state: SubscriptionListState,
    host: SubscriptionListHost,
    actions: SubscriptionListActions,
) {
    val names = buildList {
        add(FeedGroups.ALL to stringResource(Res.string.subscriptions))
        state.groups.groups.forEachIndexed { index, group -> add(index to group.name) }
        // hidden if the user doesn't use channel groups
        val hasUngrouped = state.inGroup(FeedGroups.UNGROUPED).isNotEmpty()
        if (state.groups.groups.isNotEmpty() && hasUngrouped) {
            add(FeedGroups.UNGROUPED to stringResource(Res.string.ungrouped_channels))
        }
    }
    Row(verticalAlignment = Alignment.CenterVertically) {
        Row(
            Modifier.weight(1f).horizontalScroll(rememberScrollState()).padding(horizontal = 16.dp),
            Arrangement.spacedBy(8.dp),
        ) {
            names.forEach { (group, name) ->
                FilterChip(
                    group == state.group,
                    { actions.select(group) },
                    { Text("$name (${state.inGroup(group).size})") },
                )
            }
        }
        state.selectedGroup?.let { group ->
            IconButton({ host.editGroup(group) }) {
                Icon(
                    painterResource(Res.drawable.ic_edit),
                    stringResource(Res.string.tooltip_edit_groups),
                )
            }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun ChannelRow(
    subscription: Subscription,
    subscribe: SubscribeController,
    rules: ChannelRules,
    host: SubscriptionListHost,
    images: MediaImages?,
) {
    val channel = subscription.toChannelInfo()
    // next to the buttons, large text would be too narrow for its words
    val isLargeText = LocalDensity.current.fontScale > LargeFontScale
    val open = { host.openChannel(channel) }
    Row(
        Modifier.fillMaxWidth()
            .combinedClickable(onClick = open, onLongClick = { host.showOptions(channel) })
            .padding(start = 16.dp, end = 8.dp, top = 4.dp, bottom = 4.dp),
        Arrangement.spacedBy(12.dp),
        Alignment.CenterVertically,
    ) {
        channel.avatarUrl?.let { Avatar(it, channel.name, images, open) }
        Column(Modifier.weight(1f)) {
            Text(channel.name, maxLines = 2, overflow = TextOverflow.Ellipsis)
            if (isLargeText) Buttons(channel, subscribe, rules, host)
        }
        if (!isLargeText) Buttons(channel, subscribe, rules, host)
    }
}

@Composable
private fun Buttons(
    channel: ChannelInfo,
    subscribe: SubscribeController,
    rules: ChannelRules,
    host: SubscriptionListHost,
) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        NotificationButton(channel.id, subscribe, rules)
        MusicRemovalButton(channel.id, rules, host::onMusicRemovalChanged)
        SubscribeButton(channel, subscribe)
    }
}

@Composable
private fun End(state: SubscriptionListState, actions: SubscriptionListActions) {
    Column(
        Modifier.fillMaxWidth().padding(vertical = 32.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        when {
            state.isLoading -> CircularProgressIndicator()
            state.hasFailed -> {
                Text(stringResource(Res.string.unknown_error))
                TextButton(actions.retry) { Text(stringResource(Res.string.retry)) }
            }
            else -> Text(stringResource(Res.string.emptyList))
        }
    }
}
