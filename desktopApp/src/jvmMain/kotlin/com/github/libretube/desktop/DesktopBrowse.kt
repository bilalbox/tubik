package com.github.libretube.desktop

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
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
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEvent
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.isAltPressed
import androidx.compose.ui.input.key.isCtrlPressed
import androidx.compose.ui.input.key.isMetaPressed
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.LifecycleRegistry
import coil3.ImageLoader
import coil3.PlatformContext
import coil3.disk.DiskCache
import coil3.network.okhttp.OkHttpNetworkFetcherFactory
import com.github.libretube.db.obj.SearchHistoryItem
import com.github.libretube.desktop.player.DesktopPlayerHooks
import com.github.libretube.desktop.player.DesktopPlayerLayer
import com.github.libretube.desktop.player.DesktopPlayerShortcuts
import com.github.libretube.desktop.player.PlayerShortcut
import com.github.libretube.domain.DomainRuntime
import com.github.libretube.enums.PlaylistType
import com.github.libretube.helpers.NewPipeExtractorInstance
import com.github.libretube.repo.FeedRefresh
import com.github.libretube.shared.ui.app.BrowseHost
import com.github.libretube.shared.ui.app.BrowseRuntime
import com.github.libretube.shared.ui.app.BrowseShell
import com.github.libretube.shared.ui.app.FeedSession
import com.github.libretube.shared.ui.app.PlayRequest
import com.github.libretube.shared.ui.app.ShellFrame
import com.github.libretube.shared.ui.browse.BrowseLayout
import com.github.libretube.shared.ui.browse.MediaImages
import com.github.libretube.shared.ui.navigation.BackAction
import com.github.libretube.shared.ui.navigation.ScreenPinState
import com.github.libretube.shared.ui.navigation.SearchBarHost
import com.github.libretube.shared.ui.navigation.TabBar
import com.github.libretube.shared.ui.navigation.TopBarActions
import com.github.libretube.shared.ui.navigation.TubikTab
import com.github.libretube.shared.ui.pin.ParentPinController
import com.github.libretube.shared.ui.pin.ParentPinDialog
import com.github.libretube.shared.ui.playlist.PlaylistDialog
import com.github.libretube.util.AccessControl
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import okio.Path.Companion.toOkioPath

private val DesktopTabs =
    listOf(TubikTab.SUBSCRIPTIONS, TubikTab.SEARCH, TubikTab.LIBRARY, TubikTab.DOWNLOADS)
private val RowColumnMinWidth = 420.dp
private val CardColumnMinWidth = 280.dp
private const val MaxRowColumns = 4
private const val MaxCardColumns = 6
private const val ImageDiskCacheBytes = 150L * 1024 * 1024

/** Window placement + player-layer / tray hooks owned by [Main]. */
class DesktopShellHooks(
    val onPlayerLayer: (DesktopPlayerLayer) -> Unit = {},
    val windowFullscreen: Boolean = false,
    val onWindowFullscreen: (Boolean) -> Unit = {},
    val tray: DesktopTray? = null,
)

/** Browse screens on desktop, with Settings behind the top-bar menu. */
@Composable
@Suppress("LongParameterList") // Desktop shell takes bootstrap, overlay callbacks, and hooks.
fun DesktopBrowse(
    bootstrap: DesktopBootstrap,
    onSettings: () -> Unit,
    modifier: Modifier = Modifier,
    onAbout: () -> Unit = {},
    shortcutsEnabled: Boolean = true,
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
    DesktopBrowseScaffold(
        bootstrap = bootstrap,
        session = session,
        snackbar = snackbar,
        updateBanner = updateBanner,
        shortcutsEnabled = shortcutsEnabled,
        onSettings = onSettings,
        onAbout = onAbout,
        modifier = modifier,
    )
}

@Composable
@Suppress("LongParameterList")
private fun DesktopBrowseScaffold(
    bootstrap: DesktopBootstrap,
    session: DesktopBrowseSession,
    snackbar: SnackbarHostState,
    updateBanner: DesktopUpdateManifest?,
    shortcutsEnabled: Boolean,
    onSettings: () -> Unit,
    onAbout: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Scaffold(
        modifier =
            modifier.onKeyEvent { event ->
                handleDesktopKeyEvent(event, shortcutsEnabled, session, onSettings)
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
            BoxWithConstraints(Modifier.weight(1f).fillMaxWidth()) {
                val columns = (maxWidth / RowColumnMinWidth).toInt().coerceIn(1, MaxRowColumns)
                val cardColumns =
                    (maxWidth / CardColumnMinWidth).toInt().coerceIn(1, MaxCardColumns)
                val layout =
                    remember(columns, cardColumns, session.images) {
                        BrowseLayout(columns, cardColumns, images = session.images)
                    }
                BrowseShell(
                    session.browse,
                    session.frame(onSettings, onAbout),
                    layout,
                    Modifier.fillMaxSize(),
                )
            }
        }
        session.playlistDialogs.Content()
        ParentPinDialog(session.externalPin)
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
    private val scope: CoroutineScope,
    private val io: CoroutineDispatcher,
    tray: DesktopTray?,
    onNotice: (String) -> Unit,
) {
    val externalPin = ParentPinController(AccessControl.instance)
    val outside =
        DesktopOutside(
            onNotice = onNotice,
            authorizeExternal =
                externalLinkAuthorizer(AccessControl.instance, externalPin, onNotice),
        )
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
            override fun openLink(query: String): Boolean {
                val videoId = youtubeVideoId(query)
                val playlistId = if (videoId == null) youtubePlaylistId(query) else null
                return when {
                    videoId != null -> {
                        playerLayer.play(
                            PlayRequest(
                                videoId = videoId,
                                timestampSeconds = youtubeStartSeconds(query),
                            ),
                        )
                        true
                    }
                    playlistId != null -> {
                        browse.openPlaylist(playlistId, PlaylistType.PUBLIC)
                        true
                    }
                    else -> false
                }
            }

            override fun remember(query: String) {
                scope.launch(io) {
                    DomainRuntime.database().searchHistoryDao().insert(SearchHistoryItem(query))
                }
            }
        }

    val images =
        MediaImages(
            ImageLoader.Builder(PlatformContext.INSTANCE)
                .components {
                    add(
                        OkHttpNetworkFetcherFactory(
                            callFactory = { NewPipeExtractorInstance.httpClient },
                        ),
                    )
                }
                .diskCache {
                    DiskCache.Builder()
                        .directory(bootstrap.cacheDir.resolve("images").toOkioPath())
                        .maxSizeBytes(ImageDiskCacheBytes)
                        .build()
                }
                .build(),
        ) {
            true
        }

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
            images,
            addQueueToPlaylist = { playlistDialogs.show(PlaylistDialog.AddTo(null)) },
            hooks =
                DesktopPlayerHooks(
                    onOpenChannel = { browse.openChannel(it) },
                    onOpenPlaylist = { browse.openPlaylist(it, PlaylistType.PUBLIC) },
                    onSearchTag = { browse.search.search(it) },
                    onDownload = downloadStarter::enqueueVideo,
                    onSaveToPlaylist = { playlistDialogs.show(PlaylistDialog.AddTo(it)) },
                ),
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
        scope.launch(io) { DesktopNatives.ensureReady() }
        feedRefresh.start()
        bootstrap.updateChecker.start()
    }

    fun refreshActive() {
        feed.fetchFeed(FeedRefresh.Automatically) { error ->
            outside.notify(error.message ?: "Could not refresh feed")
        }
    }

    fun frame(onSettings: () -> Unit, onAbout: () -> Unit): ShellFrame =
        object : ShellFrame {
            override val bar =
                TabBar(
                    DesktopTabs,
                    browse.navigator.tab,
                    onSelect = { tab ->
                        browse.select(tab)
                        if (tab == TubikTab.SEARCH) browse.openSearch()
                    },
                )
            override val pin = ScreenPinState()
            override val actions =
                TopBarActions(
                    onPin = {},
                    onSettings = onSettings,
                    onAbout = onAbout,
                    onBack = browse::closeSearch,
                    onSearch = browse::openSearch,
                    canGoBack = browse.canGoBack,
                    onNavigateBack = { browse.perform(browse.layers.backAction) },
                    onRefresh = ::refreshActive,
                )
            override val isMiniPlayerVisible: Boolean
                get() = playerLayer.isOpen && playerLayer.position.isMini

            override val showSidebarFooter: Boolean = true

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

private fun handleDesktopKeyEvent(
    event: KeyEvent,
    shortcutsEnabled: Boolean,
    session: DesktopBrowseSession,
    onSettings: () -> Unit,
): Boolean {
    val isKeyDown = event.type == KeyEventType.KeyDown && shortcutsEnabled
    val textInputActive = session.browse.search.isFocused || session.playlistDialogs.dialog != null
    val mod = event.isCtrlPressed || event.isMetaPressed
    val isAltBack =
        isKeyDown && event.isAltPressed && event.key == Key.DirectionLeft && !textInputActive
    val shortcut = if (isKeyDown) DesktopPlayerShortcuts.parse(event) else null
    return when {
        !isKeyDown -> false
        handleGlobalShortcut(event, mod, textInputActive, session, onSettings) -> true
        isAltBack -> performBrowseBack(session.browse)
        shortcut != null -> dispatchPlayerOrBackShortcut(shortcut, session)
        else -> false
    }
}

private fun handleGlobalShortcut(
    event: KeyEvent,
    mod: Boolean,
    textInputActive: Boolean,
    session: DesktopBrowseSession,
    onSettings: () -> Unit,
): Boolean =
    when {
        mod && event.key == Key.K -> {
            session.browse.openSearch()
            true
        }
        !mod && !textInputActive && !session.playerLayer.isFullscreen && event.key == Key.Slash -> {
            session.browse.openSearch()
            true
        }
        mod && event.key == Key.Comma -> {
            onSettings()
            true
        }
        (mod && event.key == Key.R) || event.key == Key.F5 -> {
            session.refreshActive()
            true
        }
        else -> false
    }

private fun dispatchPlayerOrBackShortcut(
    shortcut: PlayerShortcut,
    session: DesktopBrowseSession,
): Boolean {
    val textInputActive = session.browse.search.isFocused || session.playlistDialogs.dialog != null
    return when {
        shortcut != PlayerShortcut.ExitOverlay && textInputActive -> false
        session.playerLayer.handleShortcut(shortcut) -> true
        shortcut == PlayerShortcut.ExitOverlay -> performBrowseBack(session.browse)
        else -> false
    }
}

private fun performBrowseBack(browse: BrowseHost): Boolean {
    val action = browse.layers.backAction
    return action != BackAction.LEAVE_APP && browse.perform(action)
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
