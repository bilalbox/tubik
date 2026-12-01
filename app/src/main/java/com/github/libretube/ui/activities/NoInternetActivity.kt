package com.github.libretube.ui.activities

import android.content.Intent
import android.os.Bundle
import android.widget.Toast
import androidx.activity.viewModels
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.view.updatePadding
import com.github.libretube.R
import com.github.libretube.constants.IntentData
import com.github.libretube.databinding.ActivityBrowseBinding
import com.github.libretube.helpers.NavigationHelper
import com.github.libretube.helpers.NetworkHelper
import com.github.libretube.shared.ui.navigation.SearchBarHost
import com.github.libretube.shared.ui.navigation.TabBar
import com.github.libretube.shared.ui.navigation.TubikTab
import com.github.libretube.ui.browse.BrowseFrame
import com.github.libretube.ui.browse.BrowseHost
import com.github.libretube.ui.browse.BrowseRoot
import com.github.libretube.ui.browse.PlayerContainer
import com.github.libretube.ui.compose.AppTheme
import com.github.libretube.ui.extensions.onSystemInsets
import com.github.libretube.ui.models.CommonPlayerViewModel

/** Shows only the Downloads. */
class NoInternetActivity : AbstractPlayerHostActivity() {
    private val playerModel: CommonPlayerViewModel by viewModels()
    private var isMiniPlayerVisible by mutableStateOf(false)

    override val browse: BrowseHost by lazy {
        BrowseHost(this, TubikTab.DOWNLOADS, NoSearch, isOffline = true)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val binding = ActivityBrowseBinding.inflate(layoutInflater)
        setContentView(binding.root)
        attachBrowse(savedInstanceState)
        playerModel.isMiniPlayerVisible.observe(this) { isMiniPlayerVisible = it }
        // there are no tabs that the mini player would have to be above
        binding.container.onSystemInsets { view, insets ->
            view.updatePadding(bottom = insets.bottom)
        }
        val player = PlayerContainer(binding.container).apply { setProgress(0f) }
        binding.browse.setContent {
            AppTheme(this) {
                BrowseRoot(
                    browse,
                    BrowseFrame(
                        TabBar(emptyList(), selected = null) {},
                        pin,
                        topBarActions,
                        isMiniPlayerVisible,
                        player,
                        audioPlayer,
                        ::retry,
                    ),
                )
            }
        }
    }

    private fun retry() {
        if (NetworkHelper.isNetworkAvailable(this)) NavigationHelper.restartMainActivity(this)
        else Toast.makeText(this, R.string.turnInternetOn, Toast.LENGTH_LONG).show()
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)

        if (intent.getBooleanExtra(IntentData.maximizePlayer, false)) {
            NavigationHelper.openAudioPlayer(this, offlinePlayer = true)
        }
    }

    // all these actions are no-ops for now because we don't have a navigation bar here
    override fun minimizePlayerContainerLayout() {}

    override fun maximizePlayerContainerLayout() {}

    override fun setPlayerContainerProgress(progress: Float) {}

    override fun clearSearchViewFocus(): Boolean = true
}

/** The Downloads are only filtered. */
private object NoSearch : SearchBarHost {
    override fun openLink(query: String) = false

    override fun remember(query: String) = Unit
}
