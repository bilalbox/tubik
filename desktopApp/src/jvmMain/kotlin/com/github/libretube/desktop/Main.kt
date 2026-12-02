package com.github.libretube.desktop

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.Button
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Window
import androidx.compose.ui.window.application
import androidx.compose.ui.window.rememberWindowState
import com.github.libretube.shared.ui.pin.ParentPinDialog
import com.github.libretube.shared.ui.settings.SettingsDestination
import com.github.libretube.shared.ui.settings.SettingsScreen
import com.github.libretube.shared.ui.theme.TubikTheme

fun main() {
    val bootstrap = DesktopBootstrap(DesktopPaths.forCurrentUser())
    bootstrap.install()
    application {
        Window(
            onCloseRequest = ::exitApplication,
            title = "Tubik",
            state = rememberWindowState(width = 1100.dp, height = 760.dp),
        ) {
            TubikTheme(isSystemInDarkTheme()) {
                Surface(Modifier.fillMaxSize()) { DesktopSettings(bootstrap) }
            }
        }
    }
}

/** Settings behind the Parent PIN, as `SettingsActivity` shows them on Android. */
@Composable
private fun DesktopSettings(bootstrap: DesktopBootstrap) {
    val scope = rememberCoroutineScope()
    val state = remember { DesktopSettingsState(bootstrap, scope).also { it.requestUnlock() } }
    LaunchedEffect(state.unlocked) { if (state.unlocked) state.refresh() }
    if (state.unlocked) {
        SettingsScreen(
            state.destination,
            state.controllers,
            state.host,
            { state.destination = it },
            { state.destination = SettingsDestination.MAIN },
        )
    } else {
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            Button(state::requestUnlock) { Text("Unlock Settings") }
        }
        ParentPinDialog(state.pin)
    }
}
