package com.github.libretube.desktop

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.Button
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.ApplicationScope
import androidx.compose.ui.window.Window
import androidx.compose.ui.window.WindowPlacement
import androidx.compose.ui.window.application
import androidx.compose.ui.window.rememberWindowState
import com.github.libretube.desktop.player.DesktopDspNatives
import com.github.libretube.desktop.player.DesktopPipContent
import com.github.libretube.desktop.player.DesktopPlayerLayer
import com.github.libretube.shared.ui.pin.ParentPinDialog
import com.github.libretube.shared.ui.settings.SettingsDestination
import com.github.libretube.shared.ui.settings.SettingsScreen
import com.github.libretube.shared.ui.theme.TubikTheme
import kotlinx.coroutines.Dispatchers

fun main(args: Array<String>) {
    maybeRunSmokeAndExit(args)
    installJavacppCacheFromResources()
    // Absolute path for tubik_dsp_jni before NativeMusicRemovalBridge is touched.
    DesktopDspNatives.installBeforeBridge()
    // Force-load Dispatchers.Main (Swing via kotlinx-coroutines-swing) before any
    // LifecycleScope / browse page opens.
    Dispatchers.Main.immediate
    val bootstrap = DesktopBootstrap(DesktopPaths.forCurrentUser())
    bootstrap.install()
    application { DesktopApplication(bootstrap) }
}

@Composable
private fun ApplicationScope.DesktopApplication(bootstrap: DesktopBootstrap) {
    val windowState = rememberWindowState(width = 1100.dp, height = 760.dp)
    var playerLayer by remember { mutableStateOf<DesktopPlayerLayer?>(null) }
    var windowVisible by remember { mutableStateOf(true) }
    val tray = remember {
        DesktopTray(
            onQuit = {
                shutdownDesktop(bootstrap)
                exitApplication()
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
    if (windowVisible) {
        MainWindow(
            bootstrap = bootstrap,
            tray = tray,
            windowState = windowState,
            onPlayerLayer = { playerLayer = it },
            onHide = { windowVisible = false },
            onExit = {
                tray.dispose()
                shutdownDesktop(bootstrap)
                exitApplication()
            },
        )
    }
    PipWindow(playerLayer)
}

@Composable
@Suppress("LongParameterList") // Window wiring needs bootstrap, tray, state, and close hooks.
private fun ApplicationScope.MainWindow(
    bootstrap: DesktopBootstrap,
    tray: DesktopTray,
    windowState: androidx.compose.ui.window.WindowState,
    onPlayerLayer: (DesktopPlayerLayer) -> Unit,
    onHide: () -> Unit,
    onExit: () -> Unit,
) {
    Window(
        onCloseRequest = {
            if (tray.isInstalled && tray.keepsRunning) onHide() else onExit()
        },
        title = "Tubik",
        icon = DesktopAppIcon.painter,
        state = windowState,
    ) {
        SideEffect(window) { DesktopAppIcon.applyTo(window) }
        TubikTheme(isSystemInDarkTheme()) {
            Surface(Modifier.fillMaxSize()) {
                DesktopApp(
                    bootstrap,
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
        }
    }
}

@Composable
private fun PipWindow(playerLayer: DesktopPlayerLayer?) {
    val layer = playerLayer
    if (layer == null || !layer.isPictureInPicture) return
    Window(
        onCloseRequest = layer::exitPictureInPicture,
        title = "Tubik",
        icon = DesktopAppIcon.painter,
        alwaysOnTop = true,
        state = rememberWindowState(width = 360.dp, height = 220.dp),
    ) {
        SideEffect(window) { DesktopAppIcon.applyTo(window) }
        TubikTheme(isSystemInDarkTheme()) { DesktopPipContent(layer) }
    }
}

private fun shutdownDesktop(bootstrap: DesktopBootstrap) {
    bootstrap.disposeDownloads()
    bootstrap.disposeBackground()
}

@Composable
private fun DesktopApp(
    bootstrap: DesktopBootstrap,
    shell: DesktopShellHooks,
) {
    var showSettings by remember { mutableStateOf(false) }
    if (showSettings) {
        DesktopSettings(bootstrap) { showSettings = false }
    } else {
        DesktopBrowse(bootstrap, onSettings = { showSettings = true }, shell = shell)
    }
}

/** Settings behind the Parent PIN, as `SettingsActivity` shows them on Android. */
@Composable
private fun DesktopSettings(bootstrap: DesktopBootstrap, onBack: () -> Unit) {
    val scope = rememberCoroutineScope()
    val state = remember { DesktopSettingsState(bootstrap, scope).also { it.requestUnlock() } }
    LaunchedEffect(state.unlocked) { if (state.unlocked) state.refresh() }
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
        )
    } else {
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            Button(state::requestUnlock) { Text("Unlock Settings") }
        }
        ParentPinDialog(state.pin)
    }
}
