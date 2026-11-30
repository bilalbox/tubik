package com.github.libretube.shared.ui.channel

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.github.libretube.api.ChannelNotAllowedException
import com.github.libretube.api.obj.Channel
import com.github.libretube.api.obj.ChannelTab
import com.github.libretube.shared.ui.library.attempt
import kotlin.coroutines.cancellation.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

/**
 * @property id never a handle: rules about a channel must only be stored under its ID
 * @property tabs the first one is always the channel's videos
 */
data class ChannelDetails(val id: String, val channel: Channel, val tabs: List<ChannelTab>) {
    val info: ChannelInfo
        get() = ChannelInfo(id, channel.name.orEmpty(), channel.avatarUrl, channel.verified)
}

/** @property details null until the channel was found, and while the Allowlist hides it */
data class ChannelState(
    val details: ChannelDetails? = null,
    val selectedTab: Int = 0,
    val isLoading: Boolean = false,
    val isNotAllowed: Boolean = false,
    val hasFailed: Boolean = false,
)

class ChannelController(
    private val scope: CoroutineScope,
    private val source: ChannelSource,
    private val query: ChannelQuery,
) {
    var state by mutableStateOf(ChannelState())
        private set

    private var tabs by mutableStateOf<List<ChannelTabController>>(emptyList())
    private var job: Job? = null
    private var loadedWithAllowlist: Boolean? = null

    val tab: ChannelTabController?
        get() = tabs.getOrNull(state.selectedTab)

    /** Call whenever the screen is shown again: the Allowlist or its channels may have changed. */
    fun onShown() {
        val details = state.details
        when {
            loadedWithAllowlist != source.isAllowlistOn -> {
                clear()
                refresh()
            }
            details != null -> scope.launch { hideNotAllowed(details) }
            // it may have become an Allowed Channel
            state.isNotAllowed -> refresh()
        }
    }

    private suspend fun hideNotAllowed(details: ChannelDetails) {
        if (attempt { source.isAllowed(details.id) } == true) {
            tabs.forEach { it.hideNotAllowed() }
        } else {
            job?.cancel()
            clear()
            state = ChannelState(isNotAllowed = true)
        }
    }

    private fun clear() {
        tabs.forEach { it.cancel() }
        tabs = emptyList()
        state = ChannelState()
    }

    /** Loads the channel again; what is shown stays until then. */
    fun refresh() {
        job?.cancel()
        loadedWithAllowlist = source.isAllowlistOn
        state = state.copy(isLoading = true, hasFailed = false, isNotAllowed = false)
        job = scope.launch {
            try {
                val channel = source.channel(query)
                val id = checkNotNull(channel.id)
                if (!source.isAllowed(id)) throw ChannelNotAllowedException(id)
                show(id, channel)
            } catch (e: CancellationException) {
                throw e
            } catch (_: ChannelNotAllowedException) {
                clear()
                state = ChannelState(isNotAllowed = true)
            } catch (@Suppress("TooGenericExceptionCaught") _: Exception) {
                // the extractor fails in many ways, and all mean the same to the user
                state = state.copy(isLoading = false, hasFailed = true)
            }
        }
    }

    private fun show(id: String, channel: Channel) {
        val selected = state.details?.tabs?.getOrNull(state.selectedTab)?.name
        tabs.forEach { it.cancel() }
        val all = listOf(ChannelTab(VIDEOS_TAB, "")) + channel.tabs
        tabs = all.mapIndexed { index, tab ->
            val first = if (index == 0) source.videos(id, channel) else null
            ChannelTabController(scope, source, id, tab, first)
        }
        state =
            ChannelState(
                ChannelDetails(id, channel, all),
                all.indexOfFirst { it.name == selected }.coerceAtLeast(0),
            )
        tab?.loadMore()
    }

    fun selectTab(index: Int) {
        if (index !in tabs.indices) return
        state = state.copy(selectedTab = index)
        if (tabs[index].state.rows.isEmpty()) tabs[index].loadMore()
    }

    fun onWatchedChanged() {
        scope.launch { tabs.forEach { it.updateWatched() } }
    }

    private companion object {
        const val VIDEOS_TAB = "videos"
    }
}
