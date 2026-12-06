package com.github.libretube.shared.ui.browse

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.unit.dp

private val AvatarSize = 36.dp

/** A channel's picture, which opens the channel. */
@Composable
fun Avatar(
    url: String,
    channelName: String,
    images: MediaImages?,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Box(
        modifier
            .then(Modifier.size(AvatarSize))
            .clip(CircleShape)
            .background(MaterialTheme.colorScheme.surfaceContainerHighest)
            .clickable(onClickLabel = channelName, onClick = onClick),
    ) {
        images?.Show(url, Modifier.fillMaxSize())
    }
}
