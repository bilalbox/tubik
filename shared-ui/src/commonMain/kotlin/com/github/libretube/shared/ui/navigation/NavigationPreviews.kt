package com.github.libretube.shared.ui.navigation

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import com.github.libretube.shared.ui.theme.PreviewScreens
import com.github.libretube.shared.ui.theme.TubikTheme

private val NoHost =
    object : SearchBarHost {
        override fun openLink(query: String) = false

        override fun remember(query: String) = Unit
    }

private const val NewVideos = 12

private val NoActions = TopBarActions({}, {}, {})

@Composable
private fun Preview(tab: TubikTab, pin: ScreenPinState, prepare: SearchBarState.() -> Unit = {}) {
    val navigator = remember { Navigator(tab) }
    val search = remember { SearchBarState(navigator, NoHost).apply(prepare) }
    val shown = navigator.current.destination
    val screen =
        TopBarScreen(shown.title, !navigator.isAtFirstScreen, shown !is Destination.Settings)
    TubikTheme(isSystemInDarkTheme()) {
        TubikScaffold(
            TabBar(tab, mapOf(TubikTab.SUBSCRIPTIONS to NewVideos)) {},
            topBar = { TopBar(search, screen, pin, NoActions) },
        ) { padding, _ ->
            Box(Modifier.padding(padding).fillMaxSize()) { Text("Content") }
        }
    }
}

@PreviewScreens
@Composable
internal fun AppRootPreview() = Preview(TubikTab.LIBRARY, ScreenPinState(isEnabled = true))

@PreviewScreens
@Composable
internal fun SearchResultsRootPreview() =
    Preview(TubikTab.SUBSCRIPTIONS, ScreenPinState(isEnabled = true, isPinned = true)) {
        search("planets for kids")
    }

@PreviewScreens
@Composable
internal fun DownloadsRootPreview() = Preview(TubikTab.DOWNLOADS, ScreenPinState())

@PreviewScreens
@Composable
internal fun SettingsRootPreview() = Preview(TubikTab.SETTINGS, ScreenPinState(isEnabled = true))

@PreviewScreens
@Composable
internal fun NoInternetPreview() {
    TubikTheme(isSystemInDarkTheme()) { NoInternetScreen({}, {}) }
}
