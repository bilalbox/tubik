package com.github.libretube.ui.browse

import android.content.res.Configuration
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.testTagsAsResourceId
import com.github.libretube.R
import com.github.libretube.constants.PreferenceKeys
import com.github.libretube.helpers.ImageHelper
import com.github.libretube.helpers.PreferenceHelper
import com.github.libretube.shared.ui.browse.BrowseLayout
import com.github.libretube.shared.ui.browse.MediaImages
import com.github.libretube.shared.ui.navigation.NoInternetScreen
import com.github.libretube.shared.ui.navigation.TopBar
import com.github.libretube.shared.ui.navigation.TubikScaffold
import com.github.libretube.util.DataSaverMode

@OptIn(ExperimentalComposeUiApi::class)
@Composable
fun BrowseRoot(browse: BrowseHost, frame: BrowseFrame, modifier: Modifier = Modifier) {
    val density = LocalDensity.current
    TubikScaffold(
        frame.bar,
        modifier.semantics { testTagsAsResourceId = true },
        onBottomPadding = { frame.player.setClearance(with(density) { it.toPx() }) },
        barShift = frame.player::barShift,
        topBar = { TopBar(browse.search, frame.pin, frame.actions) },
    ) { padding ->
        Box(Modifier.padding(padding).consumeWindowInsets(padding).fillMaxSize()) {
            if (browse.isLanding) {
                NoInternetScreen(frame.onRetry, { browse.isLanding = false })
            } else {
                browse.Page(browseLayout(), frame.isMiniPlayerVisible)
            }
        }
    }
    browse.BackHandling()
}

@Composable
private fun browseLayout(): BrowseLayout {
    val context = LocalContext.current.applicationContext
    val images = remember {
        MediaImages(ImageHelper.imageLoader) { !DataSaverMode.isEnabled(context) }
    }
    val isPortrait = LocalConfiguration.current.orientation == Configuration.ORIENTATION_PORTRAIT
    val (key, default) =
        if (isPortrait) PreferenceKeys.GRID_COLUMNS_PORTRAIT to R.integer.grid_items
        else PreferenceKeys.GRID_COLUMNS_LANDSCAPE to R.integer.grid_items_landscape
    val value = LocalResources.current.getInteger(default).toString()
    val items = PreferenceHelper.getString(key, value).toIntOrNull() ?: 1
    // rows are as wide as two of the user's grid columns
    return BrowseLayout((items + 1) / 2, items, images = images)
}
