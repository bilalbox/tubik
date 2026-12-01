package com.github.libretube.ui.browse

import androidx.compose.runtime.Composable
import com.github.libretube.api.MediaServiceRepository
import com.github.libretube.db.DatabaseHolder
import com.github.libretube.helpers.PreferenceHelper
import com.github.libretube.shared.ui.browse.BrowseLayout
import com.github.libretube.shared.ui.search.SearchSuggestionsController
import com.github.libretube.shared.ui.search.SearchSuggestionsHost
import com.github.libretube.shared.ui.search.SearchSuggestionsScreen
import com.github.libretube.shared.ui.search.SearchSuggestionsSource
import com.github.libretube.ui.activities.AbstractPlayerHostActivity
import com.github.libretube.util.AccessControl

class SearchSuggestionsPage(activity: AbstractPlayerHostActivity) : BrowsePage(activity) {
    private val controller by lazy {
        SearchSuggestionsController(
            scope,
            SearchSuggestionsSource(
                { MediaServiceRepository.instance },
                { DatabaseHolder.Database.searchHistoryDao() },
                AccessControl.instance,
                PreferenceHelper.settingsStore,
            ),
        )
    }

    @Composable
    override fun Screen(layout: BrowseLayout) =
        SearchSuggestionsScreen(controller, host, layout, gridState = gridState)

    override fun onShown() = controller.onShown()

    override fun search(query: String) = controller.changeQuery(query)

    private val host =
        object : SearchSuggestionsHost {
            override fun search(query: String) = activity.browse.search.search(query)

            override fun edit(query: String) = activity.browse.search.edit(query)
        }
}
