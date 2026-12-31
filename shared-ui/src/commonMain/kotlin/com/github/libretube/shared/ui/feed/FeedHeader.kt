package com.github.libretube.shared.ui.feed

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.material3.AssistChip
import androidx.compose.material3.AssistChipDefaults
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.github.libretube.repo.FeedProgress
import com.github.libretube.shared.ui.resources.Res
import com.github.libretube.shared.ui.resources.all
import com.github.libretube.shared.ui.resources.channel_groups
import com.github.libretube.shared.ui.resources.feed_scope_series_only
import com.github.libretube.shared.ui.resources.ic_add
import com.github.libretube.shared.ui.resources.ic_edit
import com.github.libretube.shared.ui.resources.ic_play
import com.github.libretube.shared.ui.resources.play_all
import com.github.libretube.shared.ui.resources.ungrouped_channels
import com.github.libretube.shared.ui.resources.updating_feed
import com.github.libretube.shared.ui.theme.TubikSpacing
import org.jetbrains.compose.resources.painterResource
import org.jetbrains.compose.resources.stringResource

/** The groups to choose from, and what can be done with the chosen one. */
@Composable
internal fun GroupBar(
    state: FeedState,
    host: FeedHost,
    onChange: (FeedChoices) -> Unit,
    margin: Dp,
) {
    val choices = state.choices
    Row(
        Modifier.fillMaxWidth().padding(vertical = TubikSpacing.Xs),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Row(
            Modifier.weight(1f)
                .horizontalScroll(rememberScrollState())
                .padding(horizontal = margin)
                .selectableGroup(),
            horizontalArrangement = Arrangement.spacedBy(TubikSpacing.Sm),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (choices.episodes) {
                FilterChip(
                    choices.seriesOnly,
                    { onChange(choices.copy(seriesOnly = !choices.seriesOnly)) },
                    { Text(stringResource(Res.string.feed_scope_series_only)) },
                )
            }
            GroupChips(state, onChange)
            EditGroups(state.groups.groups.isNotEmpty(), host::editGroups)
        }
        // Episodes have a button each
        if (!choices.episodes && state.shown.rows.isNotEmpty()) {
            FilledTonalIconButton(
                { host.playGroup(choices.group) },
                Modifier.padding(start = TubikSpacing.Sm, end = margin),
            ) {
                Icon(painterResource(Res.drawable.ic_play), stringResource(Res.string.play_all))
            }
        }
    }
}

@Composable
private fun GroupChips(state: FeedState, onChange: (FeedChoices) -> Unit) {
    // there is nothing to choose from if the user doesn't use channel groups
    if (state.groups.groups.isEmpty()) return
    val names = buildList {
        add(FeedGroups.ALL to stringResource(Res.string.all))
        state.groups.groups.forEachIndexed { index, group -> add(index to group.name) }
        if (state.shown.hasUngrouped) {
            add(FeedGroups.UNGROUPED to stringResource(Res.string.ungrouped_channels))
        }
    }
    names.forEach { (group, name) ->
        FilterChip(
            group == state.choices.group,
            { onChange(state.choices.copy(group = group)) },
            { Text(name) },
        )
    }
}

/** Says what groups are as long as there are none. */
@Composable
private fun EditGroups(hasGroups: Boolean, onClick: () -> Unit) {
    val title = stringResource(Res.string.channel_groups)
    if (hasGroups) {
        IconButton(onClick) { Icon(painterResource(Res.drawable.ic_edit), title) }
    } else {
        AssistChip(
            onClick,
            { Text(title) },
            leadingIcon = {
                Icon(
                    painterResource(Res.drawable.ic_add),
                    contentDescription = null,
                    modifier = Modifier.size(AssistChipDefaults.IconSize),
                )
            },
        )
    }
}

/** How much of the feed was updated, below the videos so that they don't move. */
@Composable
internal fun FeedUpdate(progress: FeedProgress?, modifier: Modifier = Modifier) {
    if (progress == null || progress.total <= 0) return
    if (progress.currentProgress >= progress.total) return
    val label = stringResource(Res.string.updating_feed)
    LinearProgressIndicator(
        { progress.currentProgress.toFloat() / progress.total },
        modifier.fillMaxWidth().semantics { contentDescription = label },
        gapSize = 0.dp,
        drawStopIndicator = {},
    )
}
