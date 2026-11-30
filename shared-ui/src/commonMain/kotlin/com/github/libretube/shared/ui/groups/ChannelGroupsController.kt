package com.github.libretube.shared.ui.groups

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.github.libretube.db.obj.SubscriptionGroup
import com.github.libretube.repo.UserDataRepository
import com.github.libretube.shared.ui.library.attempt
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

enum class GroupNameError {
    EMPTY,
    EXISTS,
}

/** @property id of the group that is edited, or null for a new one */
data class GroupEdit(
    val id: String? = null,
    val name: String = "",
    val channels: Set<String> = emptySet(),
)

/** Channel groups. They are stored as soon as they are changed. */
class ChannelGroupsController(
    private val scope: CoroutineScope,
    private val userData: UserDataRepository,
    private val onChanged: (List<SubscriptionGroup>) -> Unit = {},
) {
    var groups by mutableStateOf<List<SubscriptionGroup>>(emptyList())
        private set

    private val mutex = Mutex()

    fun load() = change {}

    fun nameError(edit: GroupEdit): GroupNameError? {
        val name = edit.name.trim()
        return when {
            name.isEmpty() -> GroupNameError.EMPTY
            // a group is known by its name, so another one with it would be replaced
            name != edit.id && groups.any { it.id == name } -> GroupNameError.EXISTS
            else -> null
        }
    }

    fun canSave(edit: GroupEdit): Boolean = nameError(edit) == null && edit.channels.isNotEmpty()

    fun save(edit: GroupEdit) {
        if (!canSave(edit)) return
        val name = edit.name.trim()
        change {
            val stored = userData.getSubscriptionGroups()
            when (edit.id) {
                null -> {
                    userData.createSubscriptionGroup(name)
                    userData.orderSubscriptionGroups(stored.map { it.id } + name)
                }
                name -> Unit
                else -> userData.renameSubscriptionGroup(edit.id, name)
            }
            val before = stored.find { it.id == edit.id }?.channels.orEmpty().toSet()
            (before - edit.channels).forEach { userData.removeFromSubscriptionGroup(name, it) }
            (edit.channels - before).forEach { userData.addToSubscriptionGroup(name, it) }
        }
    }

    fun delete(group: SubscriptionGroup) = change { userData.deleteSubscriptionGroup(group.id) }

    fun move(group: SubscriptionGroup, by: Int) = change {
        val ids = userData.getSubscriptionGroups().map { it.id }
        val from = ids.indexOf(group.id)
        val to = from + by
        if (from in ids.indices && to in ids.indices) {
            val moved = ids.toMutableList().apply { add(to, removeAt(from)) }
            userData.orderSubscriptionGroups(moved)
        }
    }

    fun setMember(group: SubscriptionGroup, channelId: String, isMember: Boolean) = change {
        if (isMember) userData.addToSubscriptionGroup(group.id, channelId)
        else userData.removeFromSubscriptionGroup(group.id, channelId)
    }

    private fun change(action: suspend () -> Unit) {
        scope.launch {
            mutex.withLock {
                attempt { action() }
                attempt { userData.getSubscriptionGroups() }
                    ?.let {
                        groups = it
                        onChanged(it)
                    }
            }
        }
    }
}
