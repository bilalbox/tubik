package com.github.libretube.ui.browse

import android.content.res.Configuration
import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.ViewCompositionStrategy
import androidx.compose.ui.unit.dp
import androidx.fragment.app.Fragment
import androidx.fragment.app.activityViewModels
import androidx.lifecycle.lifecycleScope
import com.github.libretube.R
import com.github.libretube.constants.PreferenceKeys
import com.github.libretube.helpers.ImageHelper
import com.github.libretube.helpers.PreferenceHelper
import com.github.libretube.repo.UserDataRepository
import com.github.libretube.shared.ui.browse.BrowseLayout
import com.github.libretube.shared.ui.browse.MediaImages
import com.github.libretube.shared.ui.browse.OptionsSheet
import com.github.libretube.shared.ui.browse.SheetItem
import com.github.libretube.shared.ui.groups.AddToGroupSheet
import com.github.libretube.shared.ui.groups.ChannelGroupsController
import com.github.libretube.ui.base.BaseActivity
import com.github.libretube.ui.compose.AppTheme
import com.github.libretube.ui.models.CommonPlayerViewModel
import com.github.libretube.ui.models.SubscriptionsViewModel
import com.github.libretube.util.DataSaverMode
import kotlinx.coroutines.launch

/** Hosts a shared Compose screen in the navigation graph and next to the mini player. */
abstract class ComposeBrowseFragment : Fragment() {
    private val playerViewModel: CommonPlayerViewModel by activityViewModels()
    private var isMiniPlayerVisible by mutableStateOf(false)
    private var gridItems by mutableIntStateOf(1)
    private var sheet by mutableStateOf<Sheet?>(null)
    private var groupedChannel by mutableStateOf<String?>(null)
    private val subscriptionsModel: SubscriptionsViewModel by activityViewModels()

    protected val groups by lazy {
        ChannelGroupsController(lifecycleScope, UserDataRepository.instance) {
            subscriptionsModel.groups.value = it
        }
    }
    private val images by lazy {
        val context = requireContext().applicationContext
        MediaImages(ImageHelper.imageLoader) { !DataSaverMode.isEnabled(context) }
    }

    /** Kept here, so that the position survives while the view is on the back stack. */
    protected val gridState = LazyGridState()

    internal val browseActivity
        get() = requireActivity() as BaseActivity

    protected class Sheet(val title: String, val items: List<SheetItem>)

    @Composable protected abstract fun Screen(layout: BrowseLayout)

    /** Reloads what the screen shows; the Allowlist may have been turned on in the meantime. */
    protected abstract fun onShown()

    protected open val miniPlayerClearance = 64.dp

    protected fun showSheet(sheet: Sheet) {
        this.sheet = sheet
    }

    /** Lets the user choose the groups a channel is in. */
    internal fun showAddToGroup(channelId: String) {
        groups.load()
        groupedChannel = channelId
    }

    internal fun scrollGridToTop() {
        lifecycleScope.launch { gridState.animateScrollToItem(0) }
    }

    override fun onCreateView(
        inflater: LayoutInflater,
        container: ViewGroup?,
        savedInstanceState: Bundle?,
    ): View {
        sheet = null
        groupedChannel = null
        gridItems = gridItems(resources.configuration.orientation)
        return ComposeView(requireContext()).apply {
            setViewCompositionStrategy(
                ViewCompositionStrategy.DisposeOnViewTreeLifecycleDestroyed,
            )
            setContent {
                AppTheme(requireContext()) {
                    val clearance = if (isMiniPlayerVisible) miniPlayerClearance else 0.dp
                    // rows are as wide as two of the user's grid columns
                    val layout = BrowseLayout((gridItems + 1) / 2, gridItems, clearance, images)
                    Screen(layout)
                    sheet?.let { OptionsSheet(it.title, it.items, { sheet = null }) }
                    groupedChannel?.let { AddToGroupSheet(groups, it, { groupedChannel = null }) }
                }
            }
        }
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        playerViewModel.isMiniPlayerVisible.observe(viewLifecycleOwner) {
            isMiniPlayerVisible = it
        }
    }

    override fun onStart() {
        super.onStart()
        onShown()
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        gridItems = gridItems(newConfig.orientation)
    }

    private fun gridItems(orientation: Int): Int {
        val (key, default) =
            when (orientation) {
                Configuration.ORIENTATION_PORTRAIT ->
                    PreferenceKeys.GRID_COLUMNS_PORTRAIT to R.integer.grid_items
                else -> PreferenceKeys.GRID_COLUMNS_LANDSCAPE to R.integer.grid_items_landscape
            }
        val items = PreferenceHelper.getString(key, resources.getInteger(default).toString())
        return items.toIntOrNull() ?: 1
    }
}
