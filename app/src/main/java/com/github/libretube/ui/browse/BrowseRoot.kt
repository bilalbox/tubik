package com.github.libretube.ui.browse

import android.content.res.Configuration
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.testTagsAsResourceId
import com.github.libretube.R
import com.github.libretube.constants.PreferenceKeys
import com.github.libretube.helpers.ImageHelper
import com.github.libretube.helpers.PreferenceHelper
import com.github.libretube.shared.ui.app.BrowseHost
import com.github.libretube.shared.ui.app.BrowseShell
import com.github.libretube.shared.ui.browse.BrowseLayout
import com.github.libretube.shared.ui.browse.MediaImages
import com.github.libretube.util.DataSaverMode

@OptIn(ExperimentalComposeUiApi::class)
@Composable
fun BrowseRoot(
    browse: BrowseHost,
    back: BrowseBack,
    frame: BrowseFrame,
    modifier: Modifier = Modifier,
) {
    BrowseShell(
        browse,
        frame,
        browseLayout(),
        modifier,
        shownSemanticsModifier = Modifier.semantics { testTagsAsResourceId = true },
    )
    back.Handling()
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
