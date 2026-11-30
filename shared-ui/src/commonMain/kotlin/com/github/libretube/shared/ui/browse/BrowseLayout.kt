package com.github.libretube.shared.ui.browse

import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/**
 * @property columns of rows, from the user's grid setting
 * @property cardColumns of cards with large thumbnails, from the same setting
 * @property bottomPadding keeps content and buttons clear of the mini player
 */
data class BrowseLayout(
    val columns: Int = 1,
    val cardColumns: Int = 1,
    val bottomPadding: Dp = 0.dp,
    val images: MediaImages? = null,
)
