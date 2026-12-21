package com.github.libretube.ui.activities

import android.content.Intent
import android.os.Bundle
import android.view.KeyEvent
import android.view.View
import androidx.activity.viewModels
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.core.content.pm.ShortcutManagerCompat
import androidx.core.net.toUri
import androidx.core.splashscreen.SplashScreen.Companion.installSplashScreen
import androidx.core.view.doOnLayout
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import com.github.libretube.BuildConfig
import com.github.libretube.R
import com.github.libretube.api.obj.StreamItem
import com.github.libretube.compat.PictureInPictureCompat
import com.github.libretube.constants.IntentData
import com.github.libretube.constants.PreferenceKeys
import com.github.libretube.db.DatabaseHelper
import com.github.libretube.db.obj.SearchHistoryItem
import com.github.libretube.helpers.IntentHelper
import com.github.libretube.helpers.NavBarHelper
import com.github.libretube.helpers.NavigationHelper
import com.github.libretube.helpers.NetworkHelper
import com.github.libretube.helpers.PreferenceHelper
import com.github.libretube.helpers.toLaunchExtras
import com.github.libretube.parcelable.PlayerData
import com.github.libretube.shared.ui.app.BrowseHost
import com.github.libretube.shared.ui.dialogs.UpdateAvailableBanner
import com.github.libretube.shared.ui.navigation.LaunchRequest
import com.github.libretube.shared.ui.navigation.SearchBarHost
import com.github.libretube.shared.ui.navigation.TabBar
import com.github.libretube.shared.ui.navigation.TubikTab
import com.github.libretube.shared.ui.playlist.PlaylistDialog
import com.github.libretube.ui.base.ActivityDialog
import com.github.libretube.ui.browse.BrowseFrame
import com.github.libretube.ui.browse.BrowseRoot
import com.github.libretube.ui.compose.AppTheme
import com.github.libretube.ui.dialogs.AppUpdateController
import com.github.libretube.ui.models.CommonPlayerViewModel
import com.github.libretube.ui.models.SubscriptionsViewModel
import com.github.libretube.ui.video.maximize
import com.github.libretube.ui.video.onKeyUp
import com.github.libretube.ui.video.onUserLeaveHint
import com.github.libretube.updater.AppUpdater
import com.github.libretube.updater.PreferenceUpdateStorage
import com.github.libretube.updater.UpdateCheckResult
import com.github.libretube.updater.UpdateManifest
import com.github.libretube.util.TextUtils
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull

class MainActivity : AbstractPlayerHostActivity() {
    private lateinit var root: View

    private val playerModel: CommonPlayerViewModel by viewModels()
    override val playlistExport = PlaylistExportPicker(this)

    private val tabs by lazy { NavBarHelper.tabs() }
    private var isMiniPlayerVisible by mutableStateOf(false)
    private var newVideos by mutableIntStateOf(0)
    private var updateBanner by mutableStateOf<UpdateManifest?>(null)

    private val searchHost: SearchBarHost =
        object : SearchBarHost {
            override fun openLink(query: String): Boolean {
                if (query.toHttpUrlOrNull() == null) return false
                val intent = IntentHelper.resolveType(query.toUri())
                val request = LaunchRequest.of(intent.toLaunchExtras())
                val isLink = request != null && request !is LaunchRequest.Search
                if (isLink) openLink(request, intent)
                return isLink
            }

            private fun openLink(request: LaunchRequest, intent: Intent) {
                browse.navigator.leaveSearch()
                launch(request, intent)
            }

            override fun remember(query: String) = addSearchQueryToHistory(query)
        }

    override val browse: BrowseHost by lazy { createBrowse(tabs.start, searchHost) }

    override fun onCreate(savedInstanceState: Bundle?) {
        installSplashScreen()
        super.onCreate(savedInstanceState)

        // show noInternet Activity if no internet available on app startup
        if (!NetworkHelper.isNetworkAvailable(this)) {
            val noInternetIntent = Intent(this, NoInternetActivity::class.java)
            startActivity(noInternetIntent)
            finish()
            return
        }

        root = setBrowseContent {
            AppTheme(this) {
                Column(Modifier.fillMaxSize()) {
                    val banner = updateBanner
                    banner?.let { manifest ->
                        UpdateAvailableBanner(
                            message =
                                getString(
                                    R.string.update_summary_available,
                                    manifest.versionName,
                                    BuildConfig.VERSION_NAME,
                                ),
                            onDownload = { startUpdateInstall(manifest) },
                            onDismiss = { updateBanner = null },
                            modifier =
                                Modifier.background(MaterialTheme.colorScheme.secondaryContainer)
                                    .statusBarsPadding(),
                        )
                    }
                    Box(
                        Modifier.weight(1f)
                            .fillMaxWidth()
                            .then(
                                if (banner != null) {
                                    Modifier.consumeWindowInsets(WindowInsets.statusBars)
                                } else {
                                    Modifier
                                },
                            ),
                    ) {
                        BrowseRoot(browse, browseBack, frame())
                    }
                }
            }
        }
        attachBrowse(savedInstanceState)
        playerModel.isMiniPlayerVisible.observe(this) { isMiniPlayerVisible = it }

        // handle error logs
        PreferenceHelper.getErrorLog()
            .ifBlank { null }
            ?.let {
                if (!BuildConfig.DEBUG) dialogs.showErrorLog()
            }

        setupSubscriptionsBadge()
        checkForAppUpdateOnStartup()

        // what was asked for before the activity was recreated was already done
        if (savedInstanceState == null) launch(intent)

        showUserInfoDialogIfNeeded()
    }

    private fun frame() =
        BrowseFrame(
            TabBar(
                tabs.visible,
                browse.navigator.tab,
                mapOf(TubikTab.SUBSCRIPTIONS to newVideos),
                ::selectTab,
            ),
            screenPin,
            topBarActions,
            isMiniPlayerVisible,
            videoPlayer,
            audioPlayer,
        )

    private fun checkForAppUpdateOnStartup() {
        val updater = AppUpdater.getInstance(this)
        (updater.cachedState().result as? UpdateCheckResult.UpdateAvailable)?.let {
            updateBanner = it.manifest
        }
        if (!PreferenceUpdateStorage.autoUpdateCheckEnabled) return
        lifecycleScope.launch {
            val result = withContext(Dispatchers.IO) { updater.checkForUpdate() }
            (result.getOrNull() as? UpdateCheckResult.UpdateAvailable)?.let {
                updateBanner = it.manifest
            }
        }
    }

    private fun startUpdateInstall(manifest: UpdateManifest) {
        updateBanner = null
        dialogs.show(
            ActivityDialog.Update(
                AppUpdateController(
                    context = this,
                    scope = lifecycleScope,
                    onStateUpdated = {},
                    initialManifest = manifest,
                    autoInstall = true,
                ),
            ),
        )
    }

    private fun selectTab(tab: TubikTab) {
        if (tab == TubikTab.SUBSCRIPTIONS) newVideos = 0
        browse.select(tab)
    }

    /** Initialize the notification badge showing the amount of new videos */
    private fun setupSubscriptionsBadge() {
        if (
            !PreferenceHelper.getBoolean(
                PreferenceKeys.NEW_VIDEOS_BADGE,
                false,
            )
        ) {
            return
        }

        feedSession.fetchSubscriptions(SubscriptionsViewModel.serverError(this))

        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                feedSession.videoFeed.collect(::countNewVideos)
            }
        }
    }

    private fun countNewVideos(feed: List<StreamItem>?) {
        val lastCheckedFeedTime = PreferenceHelper.getLastCheckedFeedTime(seenByUser = true)
        val lastSeenVideoIndex =
            feed
                .orEmpty()
                .filter { !it.isUpcoming }
                .indexOfFirst { it.uploaded <= lastCheckedFeedTime }
        if (lastSeenVideoIndex >= 1) newVideos = lastSeenVideoIndex
    }

    private fun addSearchQueryToHistory(query: String) {
        val searchHistoryEnabled =
            PreferenceHelper.getBoolean(PreferenceKeys.SEARCH_HISTORY_TOGGLE, true)
        if (searchHistoryEnabled && query.isNotEmpty()) {
            lifecycleScope.launch(Dispatchers.IO) {
                val newItem = SearchHistoryItem(query.trim())
                DatabaseHelper.addToSearchHistory(newItem)
            }
        }
    }

    private fun launch(intent: Intent) {
        // If activity is running in PiP mode, then start it in front.
        if (PictureInPictureCompat.isInPictureInPictureMode(this)) {
            val nIntent = Intent(this, MainActivity::class.java)
            nIntent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
            startActivity(nIntent)
        }
        intent.getStringExtra(IntentData.fragmentToOpen)?.let {
            ShortcutManagerCompat.reportShortcutUsed(this, it)
        }
        LaunchRequest.of(intent.toLaunchExtras())?.let { launch(it, intent) }
    }

    private fun launch(request: LaunchRequest, intent: Intent) {
        when (request) {
            LaunchRequest.ShowVideoPlayer -> videoPlayer.maximize()
            is LaunchRequest.ShowAudioPlayer -> showAudioPlayer(request.isOffline)
            is LaunchRequest.Open -> browse.open(request.destination)
            is LaunchRequest.Select -> selectTab(request.tab)
            is LaunchRequest.SaveVideos -> saveVideos(request.videoIds, intent)
            // the mini player must know where the tabs are
            is LaunchRequest.Play ->
                root.doOnLayout {
                    it.post { navigationVideo(request.videoId, request.seconds) }
                }
            is LaunchRequest.Search -> browse.search.search(request.query)
        }
    }

    /** Maximizes the audio player, or shows a new one for what is being played. */
    private fun showAudioPlayer(isOffline: Boolean) {
        if (audioPlayer.isOpen) audioPlayer.session.position.maximize()
        else NavigationHelper.openAudioPlayer(this, offlinePlayer = isOffline)
    }

    private fun saveVideos(videoIds: List<String>, intent: Intent) {
        val name =
            intent.getStringExtra(IntentData.playlistName)?.takeIf { it.isNotEmpty() }
                ?: TextUtils.getFileSafeTimeStampNow()
        showPlaylistDialog(PlaylistDialog.ImportTemporary(name, videoIds))
    }

    private fun navigationVideo(videoId: String, timestamp: Long) {
        NavigationHelper.navigateVideo(
            context = this@MainActivity,
            playerData =
                PlayerData(
                    videoId = videoId,
                    timestamp = timestamp,
                ),
        )
    }

    override fun onUserLeaveHint() {
        super.onUserLeaveHint()
        videoPlayer.onUserLeaveHint()
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        this.intent = intent
        launch(intent)
    }

    override fun onKeyUp(keyCode: Int, event: KeyEvent?): Boolean {
        // don't forward key events to the player while the search text input is used
        if (browse.search.isFocused) return false

        if (videoPlayer.onKeyUp(keyCode, event)) {
            return true
        }

        return super.onKeyUp(keyCode, event)
    }

    private fun showUserInfoDialogIfNeeded() {
        // don't show the update information dialog for debug builds
        if (BuildConfig.DEBUG) return

        val lastShownVersionCode =
            PreferenceHelper.getInt(PreferenceKeys.LAST_SHOWN_INFO_MESSAGE_VERSION_CODE, -1)

        // mapping of version code to info message
        val infoMessages = emptyList<Pair<Int, String>>()

        val message =
            infoMessages
                .lastOrNull { (versionCode, _) -> versionCode > lastShownVersionCode }
                ?.second ?: return

        MaterialAlertDialogBuilder(this)
            .setTitle(R.string.update_information)
            .setMessage(message)
            .setNegativeButton(R.string.okay, null)
            .setPositiveButton(R.string.never_show_again) { _, _ ->
                PreferenceHelper.putInt(
                    PreferenceKeys.LAST_SHOWN_INFO_MESSAGE_VERSION_CODE,
                    BuildConfig.VERSION_CODE,
                )
            }
            .show()
    }
}
