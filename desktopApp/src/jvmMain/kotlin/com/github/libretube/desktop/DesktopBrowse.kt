package com.github.libretube.desktop

import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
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
import com.github.libretube.desktop.player.DesktopPlayerHooks
import com.github.libretube.desktop.player.DesktopPlayerLayer
import com.github.libretube.desktop.player.DesktopPlayerShortcuts
import com.github.libretube.desktop.player.PlayerShortcut
import com.github.libretube.domain.DomainRuntime
import com.github.libretube.domain.rememberSearch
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
import com.github.libretube.shared.ui.dialogs.UpdateAvailableBanner
import com.github.libretube.shared.ui.navigation.BackAction
import com.github.libretube.shared.ui.navigation.Destination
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

private val RowColumnMinWidth = 420.dp
private val CardColumnMinWidth = 280.dp
private const val MaxRowColumns = 4
private const val MaxCardColumns = 6

/** Window placement + player-layer / tray hooks owned by [Main]. */
class DesktopShellHooks(
    val onPlayerLayer: (DesktopPlayerLayer) -> Unit = {},
    val windowFullscreen: Boolean = false,
    val onWindowFullscreen: (Boolean) -> Unit = {},
    val tray: DesktopTray? = null,
)

/** All screens on desktop. */
@Composable
fun DesktopBrowse(
    bootstrap: DesktopBootstrap,
    appearance: DesktopAppearance,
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
        DesktopBrowseSession(bootstrap, appearance, scope, io, shell.tray) { notice = it }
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
        modifier = modifier,
    )
}

@Composable
private fun DesktopBrowseScaffold(
    bootstrap: DesktopBootstrap,
    session: DesktopBrowseSession,
    snackbar: SnackbarHostState,
    updateBanner: DesktopUpdateManifest?,
    modifier: Modifier = Modifier,
) {
    Scaffold(
        modifier = modifier.onKeyEvent { event -> handleDesktopKeyEvent(event, session) },
        snackbarHost = { SnackbarHost(snackbar) },
    ) { padding ->
        Column(Modifier.padding(padding).fillMaxSize()) {
            updateBanner?.let { manifest ->
                UpdateAvailableBanner(
                    message = "Tubik Desktop ${manifest.version} is available",
                    onDownload = {
                        bootstrap.hideUpdateBanner()
                        session.update.downloadAndInstall(manifest)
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
                    session.frame(),
                    layout,
                    Modifier.fillMaxSize(),
                )
            }
        }
        session.playlistDialogs.Content()
        DesktopUpdateDialog(session.update)
        ParentPinDialog(session.externalPin)
    }
}

/** Holds the host, feed, player and images for as long as the window is open. */
private class DesktopBrowseSession(
    private val bootstrap: DesktopBootstrap,
    appearance: DesktopAppearance,
    private val scope: CoroutineScope,
    private val io: CoroutineDispatcher,
    private val tray: DesktopTray?,
    onNotice: (String) -> Unit,
) {
    val externalPin = ParentPinController(AccessControl.instance)
    val outside =
        DesktopOutside(
            onNotice = onNotice,
            authorizeExternal =
                externalLinkAuthorizer(AccessControl.instance, externalPin, onNotice),
        )
    val update =
        DesktopUpdateController(
            scope = scope,
            updateChecker = bootstrap.updateChecker,
            updatesDir = bootstrap.cacheDir.resolve("updates"),
            openWebsite = { outside.openLink(DesktopUpdateManifests.WEBSITE_URL) },
            onNotice = onNotice,
        )
    private val settings =
        desktopSettings(
            bootstrap,
            scope,
            outside,
            appearance::notifyChanged,
            update,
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
                scope.rememberSearch(query, bootstrap.settings, io) {
                    DomainRuntime.database().searchHistoryDao()
                }
            }
        }

    val images =
        MediaImages(
            desktopImageLoader(bootstrap.cacheDir) { NewPipeExtractorInstance.httpClient },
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
            BrowseRuntime(
                platform,
                feed,
                lifecycleOwner.lifecycle,
                scope,
                settings,
            ) { env ->
                DesktopDownloadsPage(env, downloads)
            },
            TubikTab.SUBSCRIPTIONS,
            searchHost,
        )

    /** Whether keys are typed into something. */
    val needsKeys: Boolean
        get() = browse.search.isFocused || playlistDialogs.dialog != null

    /** Keys such as Space work the switches there, and not the player. */
    val showsSettings: Boolean
        get() =
            playerLayer.position.isMini.or(!playerLayer.isOpen) &&
                browse.navigator.current.destination is Destination.Settings

    fun startBackgroundWork() {
        scope.launch(io) { DesktopNatives.ensureReady() }
        feedRefresh.start()
        bootstrap.onUpdateNotify = { manifest ->
            val rules = bootstrap.updateChecker.rules
            if (tray?.isInstalled == true && rules.shouldNotify(manifest)) {
                tray.notify("Tubik update", "Tubik Desktop ${manifest.version} is available")
                rules.markNotified(manifest)
            }
        }
        bootstrap.updateChecker.start()
    }

    fun refreshActive() {
        feed.fetchFeed(FeedRefresh.Automatically) { error ->
            outside.notify(error.message ?: "Could not refresh feed")
        }
    }

    fun frame(): ShellFrame =
        object : ShellFrame {
            override val bar = TabBar(browse.navigator.tab, onSelect = browse::select)
            override val pin = ScreenPinState()
            override val actions =
                TopBarActions(
                    onPin = {},
                    onBack = browse::closeSearch,
                    onSearch = browse::openSearch,
                    onNavigateBack = { browse.perform(browse.layers.backAction) },
                    onRefresh = ::refreshActive,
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

private fun handleDesktopKeyEvent(event: KeyEvent, session: DesktopBrowseSession): Boolean {
    val isKeyDown = event.type == KeyEventType.KeyDown
    val textInputActive = session.needsKeys
    val mod = event.isCtrlPressed || event.isMetaPressed
    val isAltBack =
        isKeyDown && event.isAltPressed && event.key == Key.DirectionLeft && !textInputActive
    val shortcut = if (isKeyDown) DesktopPlayerShortcuts.parse(event) else null
    return when {
        !isKeyDown -> false
        handleGlobalShortcut(event, mod, textInputActive, session) -> true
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
            session.browse.select(TubikTab.SETTINGS)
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
    return when {
        shortcut != PlayerShortcut.ExitOverlay && (session.needsKeys || session.showsSettings) ->
            false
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
