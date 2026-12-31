package com.github.libretube.ui.browse

import androidx.activity.BackEventCompat
import androidx.activity.ComponentActivity
import androidx.activity.OnBackPressedCallback
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import com.github.libretube.shared.ui.app.BrowseHost
import com.github.libretube.shared.ui.navigation.BackAction

/** What Back does when the player doesn't handle it. */
class BrowseBack(private val activity: ComponentActivity, private val browse: BrowseHost) {
    /** Disabled when the app would be left: only Android's own Back obeys the Screen Pin. */
    private val callback =
        object : OnBackPressedCallback(false) {
            override fun handleOnBackProgressed(backEvent: BackEventCompat) {
                // other steps, such as closing the keyboard, don't leave the screen
                if (browse.layers.backAction == BackAction.GO_BACK) {
                    browse.backProgress = backEvent.progress
                }
            }

            override fun handleOnBackCancelled() {
                browse.backProgress = 0f
            }

            override fun handleOnBackPressed() {
                browse.backProgress = 0f
                if (browse.perform(browse.layers.backAction)) return
                isEnabled = false
                activity.onBackPressedDispatcher.onBackPressed()
            }
        }

    /** Without a lifecycle, so that the player's callback is always above it. */
    fun attach() = activity.onBackPressedDispatcher.addCallback(callback)

    @Composable
    fun Handling() {
        val leavesApp = browse.layers.backAction == BackAction.LEAVE_APP
        SideEffect { callback.isEnabled = !leavesApp }
    }
}
