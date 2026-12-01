package com.github.libretube.ui.activities

import android.content.Intent
import android.os.Bundle
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.github.libretube.helpers.ScreenPinHelper
import com.github.libretube.shared.ui.navigation.ScreenPinState
import com.github.libretube.shared.ui.navigation.TopBarActions
import com.github.libretube.ui.base.BaseActivity
import com.github.libretube.ui.browse.BrowseHost
import com.github.libretube.ui.dialogs.CreatePlaylistDialog
import com.github.libretube.ui.extensions.requestScreenPin
import com.github.libretube.ui.fragments.AudioPlayerFragment
import com.github.libretube.ui.fragments.PlayerFragment
import com.github.libretube.ui.sheets.PlaylistActions
import com.github.libretube.util.AccessControl

abstract class AbstractPlayerHostActivity : BaseActivity() {
    /** The screens behind the player. */
    abstract val browse: BrowseHost

    internal val downloadExport = DownloadExportPicker(this)

    protected var pin by mutableStateOf(ScreenPinState())
        private set

    protected val topBarActions =
        TopBarActions(
            onPin = { requestScreenPin(::updatePin) },
            onSettings = { startActivity(Intent(this, SettingsActivity::class.java)) },
            onAbout = { startActivity(Intent(this, AboutActivity::class.java)) },
            onBack = { browse.closeSearch() },
            onSearch = { browse.openSearch() },
        )

    /** The state of older versions is dropped, as it has fragments that don't exist anymore. */
    override fun onCreate(savedInstanceState: Bundle?) =
        super.onCreate(savedInstanceState?.takeIf { it.containsKey(STATE_BROWSE) })

    /** Call when the activity is created, before the player can be restored. */
    protected fun attachBrowse(savedInstanceState: Bundle?) {
        savedInstanceState?.getBundle(STATE_BROWSE)?.let(browse::restore)
        browse.attach()
        listOf(
                PlaylistActions.PLAYLIST_OPTIONS_REQUEST_KEY,
                CreatePlaylistDialog.CREATE_PLAYLIST_DIALOG_REQUEST_KEY,
            )
            .forEach { key ->
                supportFragmentManager.setFragmentResultListener(key, this) { _, result ->
                    browse.currentPage?.onPlaylistEdited(result)
                }
            }
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putBundle(STATE_BROWSE, browse.save())
    }

    override fun onResume() {
        super.onResume()
        updatePin()
    }

    private fun updatePin() {
        pin =
            ScreenPinState(
                AccessControl.instance.policy.screenPinEnabled,
                ScreenPinHelper.isPinned(this),
            )
    }

    abstract fun minimizePlayerContainerLayout()

    abstract fun maximizePlayerContainerLayout()

    abstract fun setPlayerContainerProgress(progress: Float)

    abstract fun clearSearchViewFocus(): Boolean

    /**
     * Attempt to run code on the player fragment if running Returns true if a running player
     * fragment was found and the action got consumed, else false
     */
    fun runOnPlayerFragment(action: PlayerFragment.() -> Boolean): Boolean {
        return supportFragmentManager.fragments
            .filterIsInstance<PlayerFragment>()
            .firstOrNull()
            ?.let(action) ?: false
    }

    fun runOnAudioPlayerFragment(action: AudioPlayerFragment.() -> Boolean): Boolean {
        return supportFragmentManager.fragments
            .filterIsInstance<AudioPlayerFragment>()
            .firstOrNull()
            ?.let(action) ?: false
    }

    private companion object {
        const val STATE_BROWSE = "browse"
    }
}
