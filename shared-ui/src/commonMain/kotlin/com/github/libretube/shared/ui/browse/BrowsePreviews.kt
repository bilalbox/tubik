// Previews are only called by the generated screenshot tests; detekt recognizes @Preview itself but
// not multi-preview annotations.
@file:Suppress("UnusedPrivateFunction")

package com.github.libretube.shared.ui.browse

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import com.github.libretube.enums.PlaylistType
import com.github.libretube.shared.ui.navigation.TabBar
import com.github.libretube.shared.ui.navigation.TubikScaffold
import com.github.libretube.shared.ui.navigation.TubikTab
import com.github.libretube.shared.ui.theme.PreviewScreens
import com.github.libretube.shared.ui.theme.TubikTheme

@PreviewScreens
@Composable
private fun PlaylistOptionsPreview() {
    TubikTheme(isSystemInDarkTheme()) {
        Surface(Modifier.fillMaxSize()) {
            // The content only: Robolectric never settles on a Compose dialog window.
            OptionsSheetContent(
                "Science for kids",
                playlistOptions(PlaylistType.PUBLIC, isFollowed = true, hasQueue = true).map {
                    it.toSheetItem {}
                },
            )
        }
    }
}

@PreviewScreens
@Composable
private fun ScaffoldPreview() {
    TubikTheme(isSystemInDarkTheme()) {
        TubikScaffold(TabBar(TubikTab.entries, TubikTab.LIBRARY) {}) { padding ->
            Box(Modifier.padding(padding)) { Text("Content") }
        }
    }
}
