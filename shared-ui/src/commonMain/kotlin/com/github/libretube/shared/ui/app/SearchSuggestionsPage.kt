package com.github.libretube.shared.ui.app

import androidx.compose.runtime.Composable
import com.github.libretube.api.MediaServiceRepository
import com.github.libretube.domain.DomainRuntime
import com.github.libretube.shared.ui.browse.BrowseLayout
import com.github.libretube.shared.ui.search.SearchSuggestionsController
import com.github.libretube.shared.ui.search.SearchSuggestionsHost
import com.github.libretube.shared.ui.search.SearchSuggestionsScreen
import com.github.libretube.shared.ui.search.SearchSuggestionsSource
import com.github.libretube.util.AccessControl

class SearchSuggestionsPage(env: PageEnv) : BrowsePage(env) {
    private val controller by lazy {
        SearchSuggestionsController(
            scope,
            SearchSuggestionsSource(
                { MediaServiceRepository.instance },
                { DomainRuntime.databaseProvider().searchHistoryDao() },
                AccessControl.instance,
                platform.settings,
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
            override fun search(query: String) = browse.search.search(query)

            override fun edit(query: String) = browse.search.edit(query)
        }
}
