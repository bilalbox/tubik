package com.github.libretube.shared.ui.dialogs

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.ui.text.AnnotatedString
import com.github.libretube.enums.ShareObjectType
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

private val Qualities = ChoiceField("Video", listOf("No video", "1080p avc1 (52 MB)"), 1)

@PreviewScreens
@Composable
internal fun DownloadChoicesPreview() {
    TubikTheme(isSystemInDarkTheme()) {
        Surface {
            ChoicesContent(
                "Moons of Jupiter",
                isDownloaded = true,
                listOf(Qualities, ChoiceField("Audio", listOf("No audio", "128 kbps M4A"), 1)),
                listOf(1, 1),
            ) { _, _ ->
            }
        }
    }
}

@PreviewScreens
@Composable
internal fun DownloadPlaylistPreview() {
    TubikTheme(isSystemInDarkTheme()) {
        Surface {
            ChoicesContent(
                "Moons",
                isDownloaded = false,
                listOf(Qualities),
                listOf(1),
                note = "Please select the maximum audio/video quality to download.",
            ) { _, _ ->
            }
        }
    }
}

@PreviewScreens
@Composable
internal fun ShareVideoPreview() {
    TubikTheme(isSystemInDarkTheme()) {
        Surface {
            val target = ShareTarget(ShareObjectType.VIDEO, "dQw4w9WgXcQ")
            ShareContent(true, true, {}, "42", {}, target.link("42")) {}
        }
    }
}

@PreviewScreens
@Composable
internal fun PlayOfflinePreview() {
    TubikTheme(isSystemInDarkTheme()) {
        Surface { PlayOfflineContent("Moons of Jupiter", listOf("Video: MPEG_4 720p")) }
    }
}

@PreviewScreens
@Composable
internal fun UpdatePreview() {
    TubikTheme(isSystemInDarkTheme()) {
        Surface {
            UpdateContent(
                UpdateState(
                    "Version 1.3.0 is available (you have 1.2.0).",
                    "Size: 24.1 MB\nRelease notes:\nBug fixes",
                    progress = 0.4f,
                    actionLabel = "",
                ),
            )
        }
    }
}
