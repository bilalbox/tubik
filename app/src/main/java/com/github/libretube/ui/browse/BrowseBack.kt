package com.github.libretube.ui.browse

import androidx.activity.ComponentActivity
import androidx.activity.OnBackPressedCallback
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import com.github.libretube.shared.ui.navigation.BackAction
import com.github.libretube.shared.ui.navigation.OpenLayers

/** What Back does when the player doesn't handle it. */
internal class BrowseBack(private val activity: ComponentActivity, private val browse: BrowseHost) {
    private val layers
        get() =
            OpenLayers(
                isTyping = !browse.isLanding && browse.search.isTyping,
                hasOpenDownloadedPlaylist = !browse.isLanding && downloads?.isPlaylistOpen == true,
                canGoBack = browse.canGoBack,
            )

    private val downloads
        get() = browse.currentPage as? DownloadsPage

    /** Disabled when the app would be left: only Android's own Back obeys the Screen Pin. */
    private val callback =
        object : OnBackPressedCallback(false) {
            override fun handleOnBackPressed() {
                if (perform(layers.backAction)) return
                isEnabled = false
                activity.onBackPressedDispatcher.onBackPressed()
            }
        }

    /** Without a lifecycle, so that the player's callback is always above it. */
    fun attach() = activity.onBackPressedDispatcher.addCallback(callback)

    private fun perform(action: BackAction): Boolean {
        when (action) {
            BackAction.END_TYPING -> browse.search.endTyping()
            BackAction.CLOSE_DOWNLOADED_PLAYLIST -> downloads?.closePlaylist()
            BackAction.GO_BACK -> browse.goBack()
            else -> return false
        }
        return true
    }

    @Composable
    fun Handling() {
        val leavesApp = layers.backAction == BackAction.LEAVE_APP
        SideEffect { callback.isEnabled = !leavesApp }
    }
}
