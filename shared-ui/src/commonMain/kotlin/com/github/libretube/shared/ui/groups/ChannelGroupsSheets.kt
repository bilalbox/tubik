package com.github.libretube.shared.ui.groups

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material3.Checkbox
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.github.libretube.api.obj.Subscription
import com.github.libretube.db.obj.SubscriptionGroup
import com.github.libretube.extensions.toID
import com.github.libretube.shared.ui.browse.ConfirmDialog
import com.github.libretube.shared.ui.resources.Res
import com.github.libretube.shared.ui.resources.add_to_group
import com.github.libretube.shared.ui.resources.cancel
import com.github.libretube.shared.ui.resources.channel_groups
import com.github.libretube.shared.ui.resources.delete
import com.github.libretube.shared.ui.resources.group_name
import com.github.libretube.shared.ui.resources.group_name_error_empty
import com.github.libretube.shared.ui.resources.group_name_error_exists
import com.github.libretube.shared.ui.resources.groups_empty
import com.github.libretube.shared.ui.resources.ic_delete
import com.github.libretube.shared.ui.resources.ic_edit
import com.github.libretube.shared.ui.resources.ic_move_down
import com.github.libretube.shared.ui.resources.ic_move_up
import com.github.libretube.shared.ui.resources.irreversible
import com.github.libretube.shared.ui.resources.move_down
import com.github.libretube.shared.ui.resources.move_up
import com.github.libretube.shared.ui.resources.new_group
import com.github.libretube.shared.ui.resources.okay
import com.github.libretube.shared.ui.resources.search_hint
import com.github.libretube.shared.ui.resources.tooltip_edit_groups
import org.jetbrains.compose.resources.painterResource
import org.jetbrains.compose.resources.stringResource

/** All groups, of which one can be edited in the same sheet. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ChannelGroupsSheet(
    controller: ChannelGroupsController,
    subscriptions: List<Subscription>,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
    initialEdit: GroupEdit? = null,
) {
    var edit by remember { mutableStateOf(initialEdit) }
    var deleted by remember { mutableStateOf<SubscriptionGroup?>(null) }
    ModalBottomSheet(onDismiss, modifier) {
        val current = edit
        if (current == null) {
            GroupsContent(
                controller.groups,
                GroupsActions(
                    { edit = it?.toEdit() ?: GroupEdit() },
                    { deleted = it },
                    controller::move,
                ),
            )
        } else {
            GroupEditContent(
                current,
                subscriptions,
                controller,
                { edit = it },
                { if (initialEdit == null) edit = null else onDismiss() },
            )
        }
    }
    deleted?.let { group ->
        ConfirmDialog(
            group.name,
            { controller.delete(group) },
            { deleted = null },
            text = stringResource(Res.string.irreversible),
        )
    }
}

fun SubscriptionGroup.toEdit() = GroupEdit(id, name, channels.toSet())

/** @property edit a new group if there is none */
internal class GroupsActions(
    val edit: (SubscriptionGroup?) -> Unit,
    val delete: (SubscriptionGroup) -> Unit,
    val move: (SubscriptionGroup, by: Int) -> Unit,
)

@Composable
internal fun GroupsContent(
    groups: List<SubscriptionGroup>,
    actions: GroupsActions,
    modifier: Modifier = Modifier,
) {
    Column(modifier.fillMaxWidth().padding(horizontal = 16.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                stringResource(Res.string.channel_groups),
                Modifier.weight(1f),
                style = MaterialTheme.typography.titleLarge,
            )
            FilledTonalButton({ actions.edit(null) }) { Text(stringResource(Res.string.new_group)) }
        }
        LazyColumn(Modifier.fillMaxWidth()) {
            itemsIndexed(
                groups,
                key = { _, group -> group.id },
                contentType = { _, _ -> "group" },
            ) { index, group ->
                GroupRow(group, index > 0, index < groups.lastIndex, actions)
            }
        }
    }
}

@Composable
private fun GroupRow(
    group: SubscriptionGroup,
    canMoveUp: Boolean,
    canMoveDown: Boolean,
    actions: GroupsActions,
) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(group.name, Modifier.weight(1f), maxLines = 2, overflow = TextOverflow.Ellipsis)
        IconButton({ actions.move(group, -1) }, enabled = canMoveUp) {
            Icon(painterResource(Res.drawable.ic_move_up), stringResource(Res.string.move_up))
        }
        IconButton({ actions.move(group, 1) }, enabled = canMoveDown) {
            Icon(painterResource(Res.drawable.ic_move_down), stringResource(Res.string.move_down))
        }
        IconButton({ actions.edit(group) }) {
            Icon(
                painterResource(Res.drawable.ic_edit),
                stringResource(Res.string.tooltip_edit_groups),
            )
        }
        IconButton({ actions.delete(group) }) {
            Icon(painterResource(Res.drawable.ic_delete), stringResource(Res.string.delete))
        }
    }
}

@Composable
internal fun GroupEditContent(
    edit: GroupEdit,
    subscriptions: List<Subscription>,
    controller: ChannelGroupsController,
    onChange: (GroupEdit) -> Unit,
    onDone: () -> Unit,
    modifier: Modifier = Modifier,
) {
    var query by remember { mutableStateOf("") }
    val error = controller.nameError(edit)
    Column(modifier.fillMaxWidth().padding(horizontal = 16.dp)) {
        OutlinedTextField(
            edit.name,
            { onChange(edit.copy(name = it)) },
            Modifier.fillMaxWidth(),
            label = { Text(stringResource(Res.string.group_name)) },
            isError = error != null,
            supportingText = {
                when (error) {
                    GroupNameError.EMPTY -> Text(stringResource(Res.string.group_name_error_empty))
                    GroupNameError.EXISTS ->
                        Text(stringResource(Res.string.group_name_error_exists))
                    null -> Unit
                }
            },
            singleLine = true,
        )
        OutlinedTextField(
            query,
            { query = it },
            Modifier.fillMaxWidth(),
            label = { Text(stringResource(Res.string.search_hint)) },
            singleLine = true,
        )
        val filteredSubscriptions =
            remember(subscriptions, query) {
                val q = query.trim()
                if (q.isEmpty()) subscriptions
                else subscriptions.filter { it.name.contains(q, ignoreCase = true) }
            }
        LazyColumn(Modifier.fillMaxWidth().weight(1f, fill = false)) {
            items(
                filteredSubscriptions,
                key = { it.url },
                contentType = { "subscription" },
            ) {
                val id = it.url.toID()
                CheckRow(it.name, id in edit.channels) { isMember ->
                    val channels = if (isMember) edit.channels + id else edit.channels - id
                    onChange(edit.copy(channels = channels))
                }
            }
        }
        Row(Modifier.fillMaxWidth(), Arrangement.End) {
            TextButton(onDone) { Text(stringResource(Res.string.cancel)) }
            TextButton(
                {
                    controller.save(edit)
                    onDone()
                },
                enabled = controller.canSave(edit),
            ) {
                Text(stringResource(Res.string.okay))
            }
        }
    }
}

@Composable
private fun CheckRow(text: String, isChecked: Boolean, onChange: (Boolean) -> Unit) {
    Row(
        Modifier.fillMaxWidth()
            .toggleable(isChecked, role = Role.Checkbox, onValueChange = onChange)
            .padding(vertical = 12.dp),
        Arrangement.spacedBy(12.dp),
        Alignment.CenterVertically,
    ) {
        Checkbox(isChecked, onCheckedChange = null)
        Text(text, maxLines = 2, overflow = TextOverflow.Ellipsis)
    }
}

/** Which groups a channel is in. Changes apply at once. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AddToGroupSheet(
    controller: ChannelGroupsController,
    channelId: String,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
) {
    ModalBottomSheet(onDismiss, modifier) {
        AddToGroupContent(
            controller.groups,
            channelId,
            { group, isMember ->
                controller.setMember(group, channelId, isMember)
            },
        )
    }
}

@Composable
internal fun AddToGroupContent(
    groups: List<SubscriptionGroup>,
    channelId: String,
    onChange: (SubscriptionGroup, Boolean) -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(modifier.fillMaxWidth().padding(horizontal = 24.dp)) {
        Text(
            stringResource(Res.string.add_to_group),
            style = MaterialTheme.typography.titleLarge,
        )
        if (groups.isEmpty()) {
            Text(stringResource(Res.string.groups_empty), Modifier.padding(vertical = 16.dp))
        }
        LazyColumn(Modifier.fillMaxWidth()) {
            items(groups, key = { it.id }, contentType = { "group" }) { group ->
                CheckRow(group.name, channelId in group.channels) { onChange(group, it) }
            }
        }
    }
}
