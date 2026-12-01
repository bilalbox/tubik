package com.github.libretube.ui.browse

import android.os.Bundle
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.LifecycleRegistry
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.lifecycleScope
import com.github.libretube.repo.UserDataRepository
import com.github.libretube.shared.ui.browse.BrowseLayout
import com.github.libretube.shared.ui.browse.OptionsSheet
import com.github.libretube.shared.ui.browse.SheetItem
import com.github.libretube.shared.ui.groups.AddToGroupSheet
import com.github.libretube.shared.ui.groups.ChannelGroupsController
import com.github.libretube.ui.activities.AbstractPlayerHostActivity
import com.github.libretube.ui.models.SubscriptionsViewModel
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob

/** One visit of a shared Compose screen. It keeps its state until that can't be gone back to. */
abstract class BrowsePage(internal val activity: AbstractPlayerHostActivity) {
    private var sheet by mutableStateOf<Sheet?>(null)
    private var groupedChannel by mutableStateOf<String?>(null)
    private var shown: ShownLifecycle? = null

    private val subscriptionsModel
        get() = ViewModelProvider(activity)[SubscriptionsViewModel::class.java]

    /** Goes on while another screen is shown. Cancel it if there is no way back. */
    val scope =
        activity.lifecycleScope.coroutineContext.let { context ->
            CoroutineScope(context + SupervisorJob(context[Job]))
        }

    /** Ends when another screen is shown. */
    protected val shownScope: CoroutineScope
        get() = shown?.lifecycleScope ?: scope

    protected val groups by lazy {
        ChannelGroupsController(scope, UserDataRepository.instance) {
            subscriptionsModel.groups.value = it
        }
    }

    /** Kept here, so that the position survives while another screen is shown. */
    internal val gridState = LazyGridState()

    protected open val miniPlayerClearance = 64.dp

    /** Set it to scroll, such as when the shown tab is selected again. */
    internal var scrollsToTop by mutableStateOf(false)

    internal val isShown: Boolean
        get() = shown?.lifecycle?.currentState?.isAtLeast(Lifecycle.State.STARTED) == true

    protected class Sheet(val title: String, val items: List<SheetItem>)

    @Composable protected abstract fun Screen(layout: BrowseLayout)

    /** Reloads what the screen shows; the Allowlist may have been turned on in the meantime. */
    protected abstract fun onShown()

    protected open fun onHidden() = Unit

    /** @param owner lives until another screen is shown */
    protected open fun onOpened(owner: LifecycleOwner) = Unit

    /** The text in the top bar was changed, or is another one because the screen is shown. */
    open fun search(query: String) = Unit

    /** A dialog about a playlist was closed. */
    open fun onPlaylistEdited(result: Bundle) = Unit

    protected fun showSheet(sheet: Sheet) {
        this.sheet = sheet
    }

    /** Lets the user choose the groups a channel is in. */
    internal fun showAddToGroup(channelId: String) {
        groups.load()
        groupedChannel = channelId
    }

    @Composable
    internal fun Content(layout: BrowseLayout, isMiniPlayerVisible: Boolean) {
        val clearance = if (isMiniPlayerVisible) miniPlayerClearance else 0.dp
        // here, as animations need the clock of the composition
        LaunchedEffect(scrollsToTop) {
            if (scrollsToTop) gridState.animateScrollToItem(0)
            scrollsToTop = false
        }
        Screen(layout.copy(bottomPadding = clearance))
        sheet?.let { OptionsSheet(it.title, it.items, { sheet = null }) }
        groupedChannel?.let { AddToGroupSheet(groups, it, { groupedChannel = null }) }
    }

    /** From now on it is shown whenever the activity is. */
    internal fun open() {
        close()
        sheet = null
        groupedChannel = null
        scrollsToTop = false
        shown =
            ShownLifecycle(activity.lifecycle) { event ->
                    if (event == Lifecycle.Event.ON_START) onShown()
                    if (event == Lifecycle.Event.ON_STOP) onHidden()
                }
                .also {
                    onOpened(it)
                    it.follow()
                }
    }

    internal fun close() {
        shown?.end()
        shown = null
    }
}

/** Follows the activity for as long as one screen is shown. */
private class ShownLifecycle(
    private val parent: Lifecycle,
    private val onEvent: (Lifecycle.Event) -> Unit,
) : LifecycleOwner {
    override val lifecycle = LifecycleRegistry(this)
    private val observer = LifecycleEventObserver { _, event -> handle(event) }

    init {
        lifecycle.handleLifecycleEvent(Lifecycle.Event.ON_CREATE)
    }

    fun follow() = parent.addObserver(observer)

    private fun handle(event: Lifecycle.Event) {
        if (event == Lifecycle.Event.ON_CREATE) return
        lifecycle.handleLifecycleEvent(event)
        onEvent(event)
    }

    fun end() {
        parent.removeObserver(observer)
        if (lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)) {
            onEvent(Lifecycle.Event.ON_STOP)
        }
        if (lifecycle.currentState != Lifecycle.State.DESTROYED) {
            lifecycle.handleLifecycleEvent(Lifecycle.Event.ON_DESTROY)
        }
    }
}
