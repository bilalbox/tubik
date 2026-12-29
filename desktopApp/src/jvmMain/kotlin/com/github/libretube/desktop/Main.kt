package com.github.libretube.desktop

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.ApplicationScope
import androidx.compose.ui.window.Window
import androidx.compose.ui.window.WindowPlacement
import androidx.compose.ui.window.application
import androidx.compose.ui.window.rememberWindowState
import com.github.libretube.desktop.player.DesktopPipContent
import com.github.libretube.desktop.player.DesktopPlayerLayer
import com.github.libretube.shared.ui.pin.ParentPinController
import com.github.libretube.shared.ui.pin.ParentPinDialog
import com.github.libretube.shared.ui.settings.SettingsDestination
import com.github.libretube.shared.ui.settings.SettingsScreen
import com.github.libretube.shared.ui.theme.TubikTheme
import com.github.libretube.util.AccessControl
import java.awt.Dimension
import java.awt.Frame
import java.awt.Window as AwtWindow
import javax.swing.SwingUtilities
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private const val StartupNsPerMs = 1_000_000L
private const val WindowSaveDebounceMs = 400L
private const val PipMinWidth = 320
private const val PipMinHeight = 180

fun main(args: Array<String>) {
    val startNs = System.nanoTime()
    val measureStartup = "--measure-startup" in args
    maybeRunSmokeAndExit(args)
    // Force-load Dispatchers.Main (Swing via kotlinx-coroutines-swing) before any
    // LifecycleScope / browse page opens.
    Dispatchers.Main.immediate
    val bootstrap = DesktopBootstrap(DesktopPaths.forCurrentUser())
    bootstrap.install()
    if (measureStartup) {
        println("t_bootstrap_ms=${(System.nanoTime() - startNs) / StartupNsPerMs}")
    }
    application { DesktopApplication(bootstrap, measureStartup, startNs) }
}

private enum class DesktopOverlay {
    NONE,
    SETTINGS,
    ABOUT,
}

@Composable
private fun ApplicationScope.DesktopApplication(
    bootstrap: DesktopBootstrap,
    measureStartup: Boolean = false,
    startNs: Long = 0L,
) {
    val windowState = rememberPersistedWindowState(bootstrap.settings)
    var playerLayer by remember { mutableStateOf<DesktopPlayerLayer?>(null) }
    var windowVisible by remember { mutableStateOf(true) }
    var mainAwtWindow by remember { mutableStateOf<Frame?>(null) }
    val appearance = remember { DesktopAppearance(bootstrap.settings) }
    val tray = remember {
        DesktopTray(
            onQuit = {
                DesktopWindowPrefs.save(bootstrap.settings, windowState)
                shutdownDesktop(bootstrap)
                exitApplication()
            },
            onShow = {
                windowVisible = true
                SwingUtilities.invokeLater {
                    mainAwtWindow?.apply {
                        isVisible = true
                        extendedState = extendedState and Frame.ICONIFIED.inv()
                        toFront()
                        requestFocus()
                    }
                }
            },
        )
    }
    DisposableEffect(Unit) {
        tray.install()
        onDispose {
            tray.dispose()
            shutdownDesktop(bootstrap)
        }
    }
    MainWindow(
        bootstrap = bootstrap,
        appearance = appearance,
        tray = tray,
        visible = windowVisible,
        windowState = windowState,
        onWindowRef = { mainAwtWindow = it },
        onPlayerLayer = { playerLayer = it },
        onHide = {
            DesktopWindowPrefs.save(bootstrap.settings, windowState)
            windowVisible = false
        },
        onExit = {
            DesktopWindowPrefs.save(bootstrap.settings, windowState)
            tray.dispose()
            shutdownDesktop(bootstrap)
            exitApplication()
        },
        measureStartup = measureStartup,
        startNs = startNs,
    )
    LaunchedEffect(playerLayer) {
        snapshotFlow { windowVisible && !windowState.isMinimized }
            .collect { playerLayer?.countdown?.onWindowShown(it) }
    }
    PipWindow(playerLayer, appearance)
}

@OptIn(FlowPreview::class)
@Composable
private fun rememberPersistedWindowState(
    settings: com.github.libretube.data.settings.SettingsStore,
): androidx.compose.ui.window.WindowState {
    val savedBounds = remember { DesktopWindowPrefs.load(settings) }
    val windowState = remember { DesktopWindowPrefs.toWindowState(savedBounds) }
    LaunchedEffect(windowState) {
        snapshotFlow { listOf(windowState.size, windowState.position, windowState.placement) }
            .debounce(WindowSaveDebounceMs)
            .collect { DesktopWindowPrefs.save(settings, windowState) }
    }
    return windowState
}

@Composable
@Suppress("LongParameterList") // Window wiring needs bootstrap, tray, state, and close hooks.
private fun ApplicationScope.MainWindow(
    bootstrap: DesktopBootstrap,
    appearance: DesktopAppearance,
    tray: DesktopTray,
    visible: Boolean,
    windowState: androidx.compose.ui.window.WindowState,
    onWindowRef: (Frame?) -> Unit,
    onPlayerLayer: (DesktopPlayerLayer) -> Unit,
    onHide: () -> Unit,
    onExit: () -> Unit,
    measureStartup: Boolean = false,
    startNs: Long = 0L,
) {
    Window(
        onCloseRequest = {
            if (tray.isInstalled && tray.keepsRunning) onHide() else onExit()
        },
        visible = visible,
        title = "Tubik",
        icon = DesktopAppIcon.painter,
        state = windowState,
    ) {
        val currentOnWindowRef by rememberUpdatedState(onWindowRef)
        LaunchedEffect(window) {
            window.minimumSize =
                Dimension(DesktopWindowPrefs.MinWidth, DesktopWindowPrefs.MinHeight)
            currentOnWindowRef(window)
            applyDesktopWindowIcon(window)
        }
        val rev = appearance.revision
        val systemDark = isSystemInDarkTheme()
        val dark = remember(rev, systemDark) { appearance.isDark(systemDark) }
        val scheme = remember(rev, dark) { appearance.colorScheme(dark) }
        TubikTheme(dark, scheme) {
            Surface(Modifier.fillMaxSize()) {
                DesktopApp(
                    bootstrap,
                    appearance,
                    DesktopShellHooks(
                        onPlayerLayer = onPlayerLayer,
                        windowFullscreen = windowState.placement == WindowPlacement.Fullscreen,
                        onWindowFullscreen = { on ->
                            windowState.placement =
                                if (on) WindowPlacement.Fullscreen else WindowPlacement.Floating
                        },
                        tray = tray,
                    ),
                )
            }
            if (measureStartup) {
                SideEffect {
                    println("t_first_frame_ms=${(System.nanoTime() - startNs) / StartupNsPerMs}")
                    onExit()
                }
            }
        }
    }
}

@Composable
private fun PipWindow(playerLayer: DesktopPlayerLayer?, appearance: DesktopAppearance) {
    val layer = playerLayer
    if (layer == null || !layer.isPictureInPicture) return
    Window(
        onCloseRequest = layer::exitPictureInPicture,
        title = "Tubik",
        icon = DesktopAppIcon.painter,
        alwaysOnTop = true,
        state = rememberWindowState(width = 360.dp, height = 220.dp),
    ) {
        LaunchedEffect(window) {
            window.minimumSize = Dimension(PipMinWidth, PipMinHeight)
            applyDesktopWindowIcon(window)
        }
        val rev = appearance.revision
        val systemDark = isSystemInDarkTheme()
        val dark = remember(rev, systemDark) { appearance.isDark(systemDark) }
        val scheme = remember(rev, dark) { appearance.colorScheme(dark) }
        TubikTheme(dark, scheme) { DesktopPipContent(layer) }
    }
}

private suspend fun applyDesktopWindowIcon(
    window: AwtWindow,
    defaultDispatcher: CoroutineDispatcher = Dispatchers.Default,
) {
    val icons = withContext(defaultDispatcher) { DesktopAppIcon.images }
    DesktopAppIcon.applyTo(window, icons)
}

private fun shutdownDesktop(bootstrap: DesktopBootstrap) {
    bootstrap.disposeDownloads()
    bootstrap.disposeBackground()
}

@Composable
private fun DesktopApp(
    bootstrap: DesktopBootstrap,
    appearance: DesktopAppearance,
    shell: DesktopShellHooks,
) {
    var overlay by remember { mutableStateOf(DesktopOverlay.NONE) }
    val aboutPin = remember { ParentPinController(AccessControl.instance) }
    val aboutSnackbar = remember { SnackbarHostState() }
    val aboutScope = rememberCoroutineScope()
    val aboutOutside = remember {
        val onNotice: (String) -> Unit = { msg ->
            aboutScope.launch { aboutSnackbar.showSnackbar(msg) }
        }
        DesktopOutside(
            onNotice = onNotice,
            authorizeExternal = externalLinkAuthorizer(AccessControl.instance, aboutPin, onNotice),
        )
    }
    val updateController =
        rememberDesktopUpdateController(bootstrap, aboutScope, aboutOutside, aboutSnackbar)
    Box(Modifier.fillMaxSize()) {
        val browseModifier =
            if (overlay == DesktopOverlay.NONE) Modifier else Modifier.clearAndSetSemantics {}
        DesktopBrowse(
            bootstrap = bootstrap,
            onSettings = { overlay = DesktopOverlay.SETTINGS },
            onAbout = { overlay = DesktopOverlay.ABOUT },
            shortcutsEnabled = overlay == DesktopOverlay.NONE,
            onDownloadUpdate = { manifest ->
                bootstrap.hideUpdateBanner()
                updateController.downloadAndInstall(manifest)
            },
            modifier = browseModifier,
            shell = shell,
        )
        when (overlay) {
            DesktopOverlay.NONE -> Unit
            DesktopOverlay.SETTINGS ->
                Surface(Modifier.fillMaxSize()) {
                    DesktopSettings(bootstrap, appearance, updateController) {
                        overlay = DesktopOverlay.NONE
                    }
                }
            DesktopOverlay.ABOUT ->
                Scaffold(snackbarHost = { SnackbarHost(aboutSnackbar) }) { padding ->
                    DesktopAbout(
                        aboutOutside,
                        onBack = { overlay = DesktopOverlay.NONE },
                        modifier = Modifier.padding(padding),
                    )
                    ParentPinDialog(aboutPin)
                }
        }
        DesktopUpdateDialog(updateController)
        if (overlay != DesktopOverlay.ABOUT) {
            SnackbarHost(aboutSnackbar, Modifier.align(Alignment.BottomCenter))
        }
    }
}

/** Settings behind the Parent PIN, as `SettingsActivity` shows them on Android. */
@Composable
private fun rememberDesktopUpdateController(
    bootstrap: DesktopBootstrap,
    scope: kotlinx.coroutines.CoroutineScope,
    outside: DesktopOutside,
    snackbar: SnackbarHostState,
): DesktopUpdateController = remember {
    DesktopUpdateController(
        scope = scope,
        updateChecker = bootstrap.updateChecker,
        updatesDir = bootstrap.cacheDir.resolve("updates"),
        openWebsite = { outside.openLink(DesktopUpdateManifests.WEBSITE_URL) },
        onNotice = { msg -> scope.launch { snackbar.showSnackbar(msg) } },
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun DesktopSettings(
    bootstrap: DesktopBootstrap,
    appearance: DesktopAppearance,
    updateController: DesktopUpdateController,
    onBack: () -> Unit,
) {
    val scope = rememberCoroutineScope()
    val snackbar = remember { SnackbarHostState() }
    val state = remember {
        DesktopSettingsState(
                bootstrap = bootstrap,
                scope = scope,
                onNotice = { msg -> scope.launch { snackbar.showSnackbar(msg) } },
                onAppearanceChanged = appearance::notifyChanged,
                updateController = updateController,
            )
            .also { it.requestUnlock() }
    }
    LaunchedEffect(state.unlocked) { if (state.unlocked) state.refresh() }
    Scaffold(snackbarHost = { SnackbarHost(snackbar) }) { padding ->
        Box(Modifier.padding(padding).fillMaxSize()) {
            if (state.unlocked) {
                SettingsScreen(
                    state.destination,
                    state.controllers,
                    state.host,
                    { state.destination = it },
                    {
                        if (state.destination == SettingsDestination.MAIN) onBack()
                        else state.destination = SettingsDestination.MAIN
                    },
                    twoPane = true,
                    onClose = onBack,
                )
            } else {
                LockedDesktopSettings(onBack, state::requestUnlock)
                ParentPinDialog(state.pin)
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun LockedDesktopSettings(onBack: () -> Unit, onUnlock: () -> Unit) {
    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Settings") },
                navigationIcon = {
                    TextButton(
                        onClick = onBack,
                        modifier = Modifier.semantics { contentDescription = "Back" },
                    ) {
                        Text("←", style = MaterialTheme.typography.headlineSmall)
                    }
                },
                colors =
                    TopAppBarDefaults.topAppBarColors(
                        containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
                    ),
            )
        },
    ) { inner ->
        Box(Modifier.padding(inner).fillMaxSize(), contentAlignment = Alignment.Center) {
            Button(onUnlock) { Text("Unlock Settings") }
        }
    }
}
