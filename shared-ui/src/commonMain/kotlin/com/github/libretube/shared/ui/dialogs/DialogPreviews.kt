package com.github.libretube.shared.ui.dialogs

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.ui.text.AnnotatedString
import com.github.libretube.shared.ui.about.AboutHost
import com.github.libretube.shared.ui.about.AboutScreen
import com.github.libretube.shared.ui.navigation.TabSettings
import com.github.libretube.shared.ui.theme.PreviewScreens
import com.github.libretube.shared.ui.theme.TubikTheme

private object NoAbout : AboutHost {
    override val version = "1.3.2 (132)"
    override val deviceInfo = ""

    override fun license() = AnnotatedString("")

    override fun openLink(url: String) = Unit

    override fun copyLink(url: String) = Unit

    override fun copy(text: String) = Unit

    override fun share(url: String) = Unit

    override fun goBack() = Unit
}

private const val Apps = 5

// The contents only: Robolectric never settles on a Compose dialog window.

@PreviewScreens
@Composable
internal fun TabsPreview() {
    TubikTheme(isSystemInDarkTheme()) {
        Surface { TabList(TabSettings.of("1,0,-3,2", start = 2), {}) }
    }
}

@PreviewScreens
@Composable
internal fun LinkAppsPreview() {
    TubikTheme(isSystemInDarkTheme()) {
        Surface {
            LinkApps(List(Apps) { LinkApp("$it", "Browser $it", icon = null) }, {})
        }
    }
}

@PreviewScreens
@Composable
internal fun AboutPreview() {
    TubikTheme(isSystemInDarkTheme()) { AboutScreen(NoAbout) }
}
