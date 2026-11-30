// Previews are only called by the generated screenshot tests; detekt recognizes @Preview itself but
// not multi-preview annotations.
@file:Suppress("UnusedPrivateFunction")

package com.github.libretube.shared.ui.groups

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import com.github.libretube.db.obj.SubscriptionGroup
import com.github.libretube.shared.ui.theme.PreviewScreens
import com.github.libretube.shared.ui.theme.TubikTheme

private val PreviewGroups =
    listOf(
        SubscriptionGroup("Kids", listOf("UC")),
        SubscriptionGroup("Lectures and other long videos", emptyList(), 1),
    )

@Composable
private fun PreviewSheet(content: @Composable () -> Unit) {
    TubikTheme(isSystemInDarkTheme()) {
        // The content only: Robolectric never settles on a Compose dialog window.
        Surface(Modifier.fillMaxSize()) { content() }
    }
}

@PreviewScreens
@Composable
private fun ChannelGroupsPreview() = PreviewSheet {
    GroupsContent(PreviewGroups, GroupsActions({}, {}, { _, _ -> }))
}

@PreviewScreens
@Composable
private fun AddToGroupPreview() = PreviewSheet {
    AddToGroupContent(PreviewGroups, "UC", { _, _ -> })
}
