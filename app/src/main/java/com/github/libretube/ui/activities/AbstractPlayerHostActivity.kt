package com.github.libretube.ui.activities

import android.content.Intent
import android.os.Bundle
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.ComposeView
import com.github.libretube.R
import com.github.libretube.helpers.ScreenPinHelper
import com.github.libretube.shared.ui.navigation.ScreenPinState
import com.github.libretube.shared.ui.navigation.TopBarActions
import com.github.libretube.ui.audio.AudioPlayerLayer
import com.github.libretube.ui.base.BaseActivity
import com.github.libretube.ui.browse.BrowseHost
import com.github.libretube.ui.dialogs.CreatePlaylistResult
import com.github.libretube.ui.extensions.requestScreenPin
import com.github.libretube.ui.sheets.PlaylistActions
import com.github.libretube.ui.video.ScreenshotPicker
import com.github.libretube.ui.video.VideoPlayerLayer
import com.github.libretube.util.AccessControl

abstract class AbstractPlayerHostActivity : BaseActivity() {
    /** The screens behind the player. */
    abstract val browse: BrowseHost

    val audioPlayer by lazy { AudioPlayerLayer(this) }

    val videoPlayer by lazy { VideoPlayerLayer(this) }

    internal val screenshots = ScreenshotPicker(this)

    internal val downloadExport = DownloadExportPicker(this)

    protected var screenPin by mutableStateOf(ScreenPinState())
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
        super.onCreate(savedInstanceState?.takeIf { it.containsKey(STATE_VIDEO) })

    /** The whole screen, which Compose shows. */
    protected fun setBrowseContent(content: @Composable () -> Unit): ComposeView =
        ComposeView(this)
            .apply {
                id = R.id.browse
                setContent(content)
            }
            .also(::setContentView)

    /** Call when the activity is created. */
    protected fun attachBrowse(savedInstanceState: Bundle?) {
        savedInstanceState?.getBundle(STATE_BROWSE)?.let(browse::restore)
        browse.attach()
        audioPlayer.attach(savedInstanceState?.getBundle(STATE_AUDIO))
        videoPlayer.attach(savedInstanceState?.getBundle(STATE_VIDEO))
        listOf(
                PlaylistActions.PLAYLIST_OPTIONS_REQUEST_KEY,
                CreatePlaylistResult.KEY,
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
        outState.putBundle(STATE_AUDIO, audioPlayer.save())
        outState.putBundle(STATE_VIDEO, videoPlayer.save())
    }

    override fun onResume() {
        super.onResume()
        updatePin()
    }

    private fun updatePin() {
        screenPin =
            ScreenPinState(
                AccessControl.instance.policy.screenPinEnabled,
                ScreenPinHelper.isPinned(this),
            )
    }

    /** Takes the cursor out of the search. */
    fun clearSearchViewFocus() {
        browse.search.isFocused = false
    }

    /** Shows more of the screens behind the player, if there is one. */
    fun minimizePlayer() {
        if (videoPlayer.isOpen) videoPlayer.minimize()
        if (audioPlayer.isOpen) audioPlayer.session.position.minimize()
    }

    private companion object {
        const val STATE_BROWSE = "browse"
        const val STATE_AUDIO = "audio"
        const val STATE_VIDEO = "video"
    }
}
