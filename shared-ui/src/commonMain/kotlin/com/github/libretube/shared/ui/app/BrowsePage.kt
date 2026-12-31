package com.github.libretube.shared.ui.app

import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.lifecycleScope
import com.github.libretube.repo.UserDataRepository
import com.github.libretube.shared.ui.browse.BrowseLayout
import com.github.libretube.shared.ui.browse.OptionsSheet
import com.github.libretube.shared.ui.browse.SheetItem
import com.github.libretube.shared.ui.groups.AddToGroupSheet
import com.github.libretube.shared.ui.groups.ChannelGroupsController
import com.github.libretube.shared.ui.navigation.ScreenAction
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob

/**
 * What every screen is given.
 *
 * @param lifecycle of the window or activity the screens are in
 * @param scope lives as long as that does
 */
class PageEnv(
    val platform: TubikPlatform,
    val browse: BrowseHost,
    val feed: FeedSession,
    val lifecycle: Lifecycle,
    val scope: CoroutineScope,
)

/** One visit of a shared Compose screen. It keeps its state until that can't be gone back to. */
abstract class BrowsePage(val env: PageEnv) {
    private var sheet by mutableStateOf<Sheet?>(null)
    private var groupedChannel by mutableStateOf<String?>(null)
    private var shown: ShownLifecycle? = null

    protected val platform: TubikPlatform
        get() = env.platform

    protected val browse: BrowseHost
        get() = env.browse

    /** Goes on while another screen is shown. Cancel it if there is no way back. */
    val scope =
        env.scope.coroutineContext.let { context ->
            CoroutineScope(context + SupervisorJob(context[Job]))
        }

    /** Ends when another screen is shown. */
    protected val shownScope: CoroutineScope
        get() = shown?.lifecycleScope ?: scope

    protected val groups by lazy {
        ChannelGroupsController(scope, UserDataRepository.instance) { env.feed.groups.value = it }
    }

    /** Kept here, so that the position survives while another screen is shown. */
    val gridState = LazyGridState()

    protected open val miniPlayerClearance = 64.dp

    protected open val scrollToTop: suspend () -> Unit = { gridState.animateScrollToItem(0) }

    /** What the top bar offers while this is shown. */
    open val actions: List<ScreenAction>
        get() = emptyList()

    /** Set it to scroll, such as when the shown tab is selected again. */
    var scrollsToTop by mutableStateOf(false)

    val isShown: Boolean
        get() = shown?.lifecycle?.currentState?.isAtLeast(Lifecycle.State.STARTED) == true

    protected class Sheet(val title: String, val items: List<SheetItem>)

    @Composable protected abstract fun Screen(layout: BrowseLayout)

    /** Reloads what the screen shows; the Allowlist may have been turned on in the meantime. */
    abstract fun onShown()

    protected open fun onHidden() = Unit

    /** @param owner lives until another screen is shown */
    protected open fun onOpened(owner: LifecycleOwner) = Unit

    /** The text in the top bar was changed, or is another one because the screen is shown. */
    open fun search(query: String) = Unit

    /** A dialog about a playlist was closed. */
    open fun onPlaylistEdited(edit: PlaylistEdit) = Unit

    protected fun showSheet(sheet: Sheet) {
        this.sheet = sheet
    }

    /** Lets the user choose the groups a channel is in. */
    internal fun showAddToGroup(channelId: String) {
        groups.load()
        groupedChannel = channelId
    }

    @Composable
    fun Content(layout: BrowseLayout, isMiniPlayerVisible: Boolean) {
        val clearance = if (isMiniPlayerVisible) miniPlayerClearance else 0.dp
        // here, as animations need the clock of the composition
        LaunchedEffect(scrollsToTop) {
            if (scrollsToTop) scrollToTop()
            scrollsToTop = false
        }
        Screen(layout.copy(bottomPadding = clearance))
        sheet?.let { OptionsSheet(it.title, it.items, { sheet = null }) }
        groupedChannel?.let { AddToGroupSheet(groups, it, { groupedChannel = null }) }
    }

    /** From now on it is shown whenever the window or activity is. */
    fun open() {
        close()
        sheet = null
        groupedChannel = null
        scrollsToTop = false
        shown =
            ShownLifecycle(env.lifecycle) { event ->
                    if (event == Lifecycle.Event.ON_START) onShown()
                    if (event == Lifecycle.Event.ON_STOP) onHidden()
                }
                .also {
                    onOpened(it)
                    it.follow()
                }
    }

    fun close() {
        shown?.end()
        shown = null
    }
}
