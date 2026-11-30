package com.github.libretube.shared.ui.navigation

import com.github.libretube.shared.ui.resources.Res
import com.github.libretube.shared.ui.resources.downloads
import com.github.libretube.shared.ui.resources.ic_download_filled
import com.github.libretube.shared.ui.resources.ic_library
import com.github.libretube.shared.ui.resources.ic_search
import com.github.libretube.shared.ui.resources.ic_subscriptions
import com.github.libretube.shared.ui.resources.library
import com.github.libretube.shared.ui.resources.search_hint
import com.github.libretube.shared.ui.resources.subscriptions
import org.jetbrains.compose.resources.DrawableResource
import org.jetbrains.compose.resources.StringResource

/** The app's only tabs. There is no Trending or Home: every tab obeys the Allowlist. */
enum class TubikTab(internal val title: StringResource, internal val icon: DrawableResource) {
    SEARCH(Res.string.search_hint, Res.drawable.ic_search),
    SUBSCRIPTIONS(Res.string.subscriptions, Res.drawable.ic_subscriptions),
    LIBRARY(Res.string.library, Res.drawable.ic_library),
    DOWNLOADS(Res.string.downloads, Res.drawable.ic_download_filled),
}
