package com.github.libretube.shared.ui.playlist

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import com.github.libretube.api.obj.Playlists
import com.github.libretube.shared.ui.theme.PreviewScreens
import com.github.libretube.shared.ui.theme.TubikTheme

private val Choices =
    listOf("Science", "Space for kids", "Bedtime").mapIndexed { index, name ->
        Playlists(id = "$index", name = name)
    }

// The contents only: Robolectric never settles on a Compose dialog window.

@PreviewScreens
@Composable
internal fun PlaylistChoicesPreview() {
    TubikTheme(isSystemInDarkTheme()) { Surface { PlaylistChoices(Choices, Choices[1], {}) } }
}

@PreviewScreens
@Composable
internal fun ExportChoicesPreview() {
    TubikTheme(isSystemInDarkTheme()) { Surface { ExportChoices(1, {}, true, {}) } }
}
