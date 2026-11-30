package com.github.libretube.shared.ui.feed

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Checkbox
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import com.github.libretube.enums.ContentFilter
import com.github.libretube.shared.ui.resources.Res
import com.github.libretube.shared.ui.resources.alphabetic
import com.github.libretube.shared.ui.resources.alphabetic_reversed
import com.github.libretube.shared.ui.resources.hide_watched_from_feed
import com.github.libretube.shared.ui.resources.least_recent
import com.github.libretube.shared.ui.resources.least_views
import com.github.libretube.shared.ui.resources.livestreams
import com.github.libretube.shared.ui.resources.most_recent
import com.github.libretube.shared.ui.resources.most_views
import com.github.libretube.shared.ui.resources.show_upcoming_videos
import com.github.libretube.shared.ui.resources.tooltip_filter
import com.github.libretube.shared.ui.resources.tooltip_sort
import com.github.libretube.shared.ui.resources.videos
import com.github.libretube.shared.ui.resources.yt_shorts
import org.jetbrains.compose.resources.StringResource
import org.jetbrains.compose.resources.stringResource

internal val FeedSort.title: StringResource
    get() =
        when (this) {
            FeedSort.NEWEST -> Res.string.most_recent
            FeedSort.OLDEST -> Res.string.least_recent
            FeedSort.MOST_VIEWS -> Res.string.most_views
            FeedSort.LEAST_VIEWS -> Res.string.least_views
            FeedSort.CHANNEL -> Res.string.alphabetic
            FeedSort.CHANNEL_REVERSED -> Res.string.alphabetic_reversed
        }

private val ContentFilter.title: StringResource
    get() =
        when (this) {
            ContentFilter.VIDEOS -> Res.string.videos
            ContentFilter.SHORTS -> Res.string.yt_shorts
            ContentFilter.LIVESTREAMS -> Res.string.livestreams
        }

/** Changes apply at once; the sheet stays open. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun FeedFilterSheet(
    choices: FeedChoices,
    onChange: (FeedChoices) -> Unit,
    onDismiss: () -> Unit,
) {
    ModalBottomSheet(onDismiss) { FeedFilterContent(choices, onChange) }
}

@Composable
internal fun FeedFilterContent(
    choices: FeedChoices,
    onChange: (FeedChoices) -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier
            .fillMaxWidth()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 24.dp, vertical = 8.dp),
    ) {
        Title(Res.string.tooltip_filter)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            ContentFilter.entries.forEach { filter ->
                val isOn = filter in choices.content
                FilterChip(
                    isOn,
                    {
                        val content =
                            if (isOn) choices.content - filter else choices.content + filter
                        onChange(choices.copy(content = content))
                    },
                    { Text(stringResource(filter.title)) },
                )
            }
        }
        CheckRow(Res.string.show_upcoming_videos, choices.showUpcoming) {
            onChange(choices.copy(showUpcoming = it))
        }
        CheckRow(Res.string.hide_watched_from_feed, choices.hideWatched) {
            onChange(choices.copy(hideWatched = it))
        }
        Title(Res.string.tooltip_sort)
        Column(Modifier.selectableGroup()) {
            FeedSort.entries.forEach { sort ->
                SortRow(sort, sort == choices.sort) { onChange(choices.copy(sort = sort)) }
            }
        }
    }
}

@Composable
private fun Title(title: StringResource) {
    Text(
        stringResource(title),
        Modifier.padding(vertical = 8.dp),
        style = MaterialTheme.typography.titleMedium,
    )
}

@Composable
private fun CheckRow(title: StringResource, isOn: Boolean, onChange: (Boolean) -> Unit) {
    Row(
        Modifier.fillMaxWidth()
            .toggleable(isOn, role = Role.Checkbox, onValueChange = onChange)
            .padding(vertical = 10.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Checkbox(isOn, onCheckedChange = null)
        Text(stringResource(title))
    }
}

@Composable
private fun SortRow(sort: FeedSort, isSelected: Boolean, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth()
            .selectable(isSelected, role = Role.RadioButton, onClick = onClick)
            .padding(vertical = 10.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        RadioButton(isSelected, onClick = null)
        Text(stringResource(sort.title))
    }
}
