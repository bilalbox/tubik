package com.github.libretube.shared.ui.feed

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.github.libretube.repo.FeedProgress
import com.github.libretube.shared.ui.resources.Res
import com.github.libretube.shared.ui.resources.all
import com.github.libretube.shared.ui.resources.channel_groups
import com.github.libretube.shared.ui.resources.episodes
import com.github.libretube.shared.ui.resources.feed_scope_series_only
import com.github.libretube.shared.ui.resources.ic_edit
import com.github.libretube.shared.ui.resources.ic_filter_sort
import com.github.libretube.shared.ui.resources.subscriptions
import com.github.libretube.shared.ui.resources.tooltip_filter
import com.github.libretube.shared.ui.resources.ungrouped_channels
import com.github.libretube.shared.ui.resources.updating_feed
import com.github.libretube.shared.ui.resources.videos
import org.jetbrains.compose.resources.painterResource
import org.jetbrains.compose.resources.stringResource

@Composable
internal fun FeedHeader(state: FeedState, host: FeedHost, actions: FeedActions) {
    val choices = state.choices
    Column(
        Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Row(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            FilledTonalButton(host::showSubscriptions, Modifier.weight(1f)) {
                Text(stringResource(Res.string.subscriptions))
            }
            // sorting and the watched filter only apply to the Videos mode
            if (!choices.episodes) {
                IconButton(actions.showFilters) {
                    Icon(
                        painterResource(Res.drawable.ic_filter_sort),
                        stringResource(Res.string.tooltip_filter),
                    )
                }
            }
        }
        ModeSwitch(choices, actions.change)
        GroupChips(state, host, actions.change)
        state.loading.progress?.let { Progress(it) }
    }
}

@Composable
private fun ModeSwitch(choices: FeedChoices, onChange: (FeedChoices) -> Unit) {
    SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
        listOf(Res.string.videos to false, Res.string.episodes to true).forEachIndexed {
            index,
            (title, episodes) ->
            SegmentedButton(
                choices.episodes == episodes,
                { onChange(choices.copy(episodes = episodes)) },
                SegmentedButtonDefaults.itemShape(index, count = 2),
                label = {
                    Text(stringResource(title), overflow = TextOverflow.Ellipsis, maxLines = 1)
                },
            )
        }
    }
}

@Composable
private fun GroupChips(state: FeedState, host: FeedHost, onChange: (FeedChoices) -> Unit) {
    val choices = state.choices
    Row(
        Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).selectableGroup(),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (choices.episodes) {
            FilterChip(
                choices.seriesOnly,
                { onChange(choices.copy(seriesOnly = !choices.seriesOnly)) },
                { Text(stringResource(Res.string.feed_scope_series_only)) },
            )
        }
        IconButton(host::editGroups) {
            Icon(painterResource(Res.drawable.ic_edit), stringResource(Res.string.channel_groups))
        }
        val names = buildList {
            add(FeedGroups.ALL to stringResource(Res.string.all))
            state.groups.groups.forEachIndexed { index, group -> add(index to group.name) }
            // hidden if the user doesn't use channel groups
            if (state.shown.hasUngrouped) {
                add(FeedGroups.UNGROUPED to stringResource(Res.string.ungrouped_channels))
            }
        }
        names.forEach { (group, name) ->
            GroupChip(
                name,
                group == choices.group,
                { onChange(choices.copy(group = group)) },
                { host.playGroup(group) },
            )
        }
    }
}

private val ChipShape = RoundedCornerShape(8.dp)

/** Looks like a [FilterChip], which can't be long-pressed. */
@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun GroupChip(
    name: String,
    isSelected: Boolean,
    onClick: () -> Unit,
    onLongClick: () -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    Surface(
        Modifier.clip(ChipShape)
            .combinedClickable(onClick = onClick, onLongClick = onLongClick)
            .semantics { selected = isSelected },
        ChipShape,
        if (isSelected) colors.secondaryContainer else colors.surface,
        border = if (isSelected) null else BorderStroke(1.dp, colors.outline),
    ) {
        Text(
            name,
            Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
            style = MaterialTheme.typography.labelLarge,
        )
    }
}

@Composable
private fun Progress(progress: FeedProgress) {
    if (progress.total <= 0 || progress.currentProgress >= progress.total) return
    Column(Modifier.padding(vertical = 8.dp)) {
        LinearProgressIndicator(
            { progress.currentProgress.toFloat() / progress.total },
            Modifier.fillMaxWidth(),
        )
        Row {
            Text(stringResource(Res.string.updating_feed), Modifier.weight(1f))
            Text("${progress.currentProgress}/${progress.total}")
        }
    }
}
