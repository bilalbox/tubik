package com.github.libretube.ui.browse

import android.os.Bundle
import android.view.View
import androidx.compose.runtime.Composable
import androidx.fragment.app.activityViewModels
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import androidx.navigation.fragment.findNavController
import com.github.libretube.api.MediaServiceRepository
import com.github.libretube.constants.IntentData
import com.github.libretube.db.DatabaseHolder
import com.github.libretube.helpers.PreferenceHelper
import com.github.libretube.shared.ui.browse.BrowseLayout
import com.github.libretube.shared.ui.search.SearchSuggestionsController
import com.github.libretube.shared.ui.search.SearchSuggestionsHost
import com.github.libretube.shared.ui.search.SearchSuggestionsScreen
import com.github.libretube.shared.ui.search.SearchSuggestionsSource
import com.github.libretube.ui.activities.MainActivity
import com.github.libretube.ui.extensions.setOnBackPressed
import com.github.libretube.ui.models.SearchViewModel
import com.github.libretube.util.AccessControl
import kotlinx.coroutines.launch

class SearchSuggestionsFragment : ComposeBrowseFragment() {
    private val viewModel: SearchViewModel by activityViewModels()
    private val mainActivity
        get() = activity as? MainActivity

    private val controller by lazy {
        SearchSuggestionsController(
            lifecycleScope,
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

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        viewModel.setQuery(arguments?.getString(IntentData.query))
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        setOnBackPressed {
            if (mainActivity?.clearSearchViewFocus() != true) {
                if (!findNavController().popBackStack()) requireActivity().finish()
            }
        }
        viewLifecycleOwner.lifecycleScope.launch {
            viewLifecycleOwner.repeatOnLifecycle(Lifecycle.State.STARTED) {
                viewModel.query.collect { controller.changeQuery(it.orEmpty()) }
            }
        }
    }

    private val host =
        object : SearchSuggestionsHost {
            override fun search(query: String) {
                mainActivity?.setQuery(query, true)
            }

            override fun edit(query: String) {
                mainActivity?.setQuery(query, false)
            }
        }
}
