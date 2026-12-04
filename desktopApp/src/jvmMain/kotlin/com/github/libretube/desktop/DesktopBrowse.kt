package com.github.libretube.desktop

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.LifecycleRegistry
import coil3.ImageLoader
import coil3.PlatformContext
import coil3.network.okhttp.OkHttpNetworkFetcherFactory
import com.github.libretube.db.obj.SearchHistoryItem
import com.github.libretube.desktop.player.DesktopPlayerLayer
import com.github.libretube.desktop.player.DesktopPlayerShortcuts
import com.github.libretube.desktop.player.PlayerShortcut
import com.github.libretube.domain.DomainRuntime
import com.github.libretube.shared.ui.app.BrowseHost
import com.github.libretube.shared.ui.app.BrowseRuntime
import com.github.libretube.shared.ui.app.BrowseShell
import com.github.libretube.shared.ui.app.FeedSession
import com.github.libretube.shared.ui.app.ShellFrame
import com.github.libretube.shared.ui.browse.BrowseLayout
import com.github.libretube.shared.ui.browse.MediaImages
import com.github.libretube.shared.ui.navigation.BackAction
import com.github.libretube.shared.ui.navigation.ScreenPinState
import com.github.libretube.shared.ui.navigation.SearchBarHost
import com.github.libretube.shared.ui.navigation.TabBar
import com.github.libretube.shared.ui.navigation.TopBarActions
import com.github.libretube.shared.ui.navigation.TubikTab
import com.github.libretube.shared.ui.playlist.PlaylistDialog
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import okhttp3.OkHttpClient

private val DesktopTabs =
    listOf(TubikTab.SUBSCRIPTIONS, TubikTab.SEARCH, TubikTab.LIBRARY, TubikTab.DOWNLOADS)
private const val GridColumns = 2
private const val CardColumns = 4

/** Window placement + player-layer / tray hooks owned by [Main]. */
class DesktopShellHooks(
    val onPlayerLayer: (DesktopPlayerLayer) -> Unit = {},
    val windowFullscreen: Boolean = false,
    val onWindowFullscreen: (Boolean) -> Unit = {},
    val tray: DesktopTray? = null,
)

/** Browse screens on desktop, with Settings behind the top-bar menu. */
@Composable
fun DesktopBrowse(
    bootstrap: DesktopBootstrap,
    onSettings: () -> Unit,
    modifier: Modifier = Modifier,
    io: CoroutineDispatcher = Dispatchers.IO,
    shell: DesktopShellHooks = DesktopShellHooks(),
) {
    val scope = rememberCoroutineScope()
    val snackbar = remember { SnackbarHostState() }
    var notice by remember { mutableStateOf<String?>(null) }
    val updateBanner by bootstrap.updateAvailable.collectAsState()
    LaunchedEffect(notice) {
        val message = notice ?: return@LaunchedEffect
        snackbar.showSnackbar(message)
        notice = null
    }
    val session = remember {
        DesktopBrowseSession(bootstrap, scope, io, shell.tray) { notice = it }
    }
    DisposableEffect(Unit) {
        shell.onPlayerLayer(session.playerLayer)
        session.startBackgroundWork()
        onDispose(session::dispose)
    }
    LaunchedEffect(session.playerLayer) {
        snapshotFlow { session.playerLayer.isFullscreen }.collect(shell.onWindowFullscreen)
    }
    SideEffect {
        if (session.playerLayer.isOpen) {
            session.playerLayer.applyFullscreen(shell.windowFullscreen)
        }
    }
    Scaffold(
        modifier =
            modifier.onPreviewKeyEvent { event ->
                if (event.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
                val shortcut = DesktopPlayerShortcuts.parse(event) ?: return@onPreviewKeyEvent false
                if (session.playerLayer.handleShortcut(shortcut)) return@onPreviewKeyEvent true
                // Escape falls through to browse back when no fullscreen/PiP overlay is active.
                if (shortcut != PlayerShortcut.ExitOverlay) return@onPreviewKeyEvent false
                val action = session.browse.layers.backAction
                action != BackAction.LEAVE_APP && session.browse.perform(action)
            },
        snackbarHost = { SnackbarHost(snackbar) },
    ) { padding ->
        Column(Modifier.padding(padding).fillMaxSize()) {
            updateBanner?.let { manifest ->
                UpdateAvailableBanner(
                    version = manifest.version,
                    onDownload = {
                        session.outside.openLink(DesktopUpdateManifests.WEBSITE_URL)
                    },
                    onDismiss = bootstrap::dismissUpdateBanner,
                )
            }
            BrowseShell(
                session.browse,
                session.frame(onSettings),
                session.layout,
                Modifier.fillMaxSize(),
            )
        }
        session.playlistDialogs.Content()
    }
}

@Composable
private fun UpdateAvailableBanner(
    version: String,
    onDownload: () -> Unit,
    onDismiss: () -> Unit,
) {
    Surface(
        color = MaterialTheme.colorScheme.secondaryContainer,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Row(
            Modifier.padding(horizontal = 16.dp, vertical = 8.dp).fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                "Tubik Desktop $version is available",
                style = MaterialTheme.typography.bodyMedium,
                modifier = Modifier.weight(1f),
            )
            TextButton(onDownload) { Text("Download") }
            TextButton(onDismiss) { Text("Later") }
        }
    }
}

/** Holds the host, feed, player and images for as long as the window is open. */
private class DesktopBrowseSession(
    private val bootstrap: DesktopBootstrap,
    scope: CoroutineScope,
    private val io: CoroutineDispatcher,
    tray: DesktopTray?,
    onNotice: (String) -> Unit,
) {
    val outside = DesktopOutside(onNotice)
    private val lifecycleOwner = WindowLifecycle()
    private val feed = FeedSession(scope, io) { bootstrap.settings }
    private val downloads =
        DesktopDownloadController(bootstrap.downloadHost, scope).also {
            bootstrap.onDownloadNotice = onNotice
        }
    private val downloadStarter = DesktopDownloadStarter(bootstrap, scope, onNotice)
    private val playlistDownloadEnqueue =
        DesktopPlaylistDownloadEnqueue(bootstrap, downloadStarter, scope, onNotice)
    private val feedRefresh =
        DesktopFeedRefreshScheduler(
            scope = scope,
            settings = bootstrap.settings,
            feed = feed,
            io = io,
            onNewVideos = { notice -> announceNewVideos(tray, notice, onNotice) },
            onError = onNotice,
        )
    private val searchHost =
        object : SearchBarHost {
            override fun openLink(query: String) = false

            override fun remember(query: String) {
                scope.launch(io) {
                    DomainRuntime.database().searchHistoryDao().insert(SearchHistoryItem(query))
                }
            }
        }

    val layout =
        BrowseLayout(
            columns = GridColumns,
            cardColumns = CardColumns,
            images =
                MediaImages(
                    ImageLoader.Builder(PlatformContext.INSTANCE)
                        .components { add(OkHttpNetworkFetcherFactory(OkHttpClient())) }
                        .build(),
                ) {
                    true
                },
        )

    val playlistDialogs: DesktopPlaylistDialogs =
        DesktopPlaylistDialogs(
            scope,
            io,
            bootstrap.settings,
            outside,
            onEdited = { edit -> browse.currentPage?.onPlaylistEdited(edit) },
        )

    val playerLayer =
        DesktopPlayerLayer(
            scope,
            bootstrap.settings,
            outside,
            layout.images,
            addQueueToPlaylist = { playlistDialogs.show(PlaylistDialog.AddTo(null)) },
        )

    private val platform =
        DesktopTubikPlatform(
            bootstrap.settings,
            outside,
            io,
            onPlay = playerLayer::play,
            onDownload = downloadStarter::enqueueVideo,
            onPlaylistDownload = playlistDownloadEnqueue::enqueue,
            playlistDialogs = playlistDialogs,
        )

    val browse: BrowseHost =
        BrowseHost(
            BrowseRuntime(platform, feed, lifecycleOwner.lifecycle, scope) { env ->
                DesktopDownloadsPage(env, downloads)
            },
            TubikTab.SUBSCRIPTIONS,
            searchHost,
        )

    fun startBackgroundWork() {
        feedRefresh.start()
        bootstrap.updateChecker.start()
    }

    fun frame(onSettings: () -> Unit): ShellFrame =
        object : ShellFrame {
            override val bar = TabBar(DesktopTabs, browse.navigator.tab, onSelect = browse::select)
            override val pin = ScreenPinState()
            override val actions =
                TopBarActions(
                    onPin = {},
                    onSettings = onSettings,
                    onAbout = { outside.notify("Tubik Desktop ${DesktopVersion.NAME}") },
                    onBack = browse::closeSearch,
                    onSearch = browse::openSearch,
                )
            override val isMiniPlayerVisible: Boolean
                get() = playerLayer.isOpen && playerLayer.position.isMini

            override val onRetry: () -> Unit = {}

            override fun playerProgress(): Float =
                if (playerLayer.isOpen) playerLayer.position.progress else 1f

            override fun playerFills() = playerLayer.fills

            @Composable
            override fun Players(bottom: Dp) {
                playerLayer.Content(bottom)
            }
        }

    fun dispose() {
        feedRefresh.stop()
        downloads.stop()
        playerLayer.dispose()
        lifecycleOwner.destroy()
    }
}

private fun announceNewVideos(
    tray: DesktopTray?,
    notice: NewVideoNotice,
    onNotice: (String) -> Unit,
) {
    if (tray?.isInstalled == true) {
        tray.notify(notice.title, notice.body)
    } else {
        onNotice("${notice.title}: ${notice.body}")
    }
}

private class WindowLifecycle : LifecycleOwner {
    private val registry = LifecycleRegistry(this).apply { currentState = Lifecycle.State.RESUMED }

    override val lifecycle: Lifecycle
        get() = registry

    fun destroy() {
        registry.currentState = Lifecycle.State.DESTROYED
    }
}
