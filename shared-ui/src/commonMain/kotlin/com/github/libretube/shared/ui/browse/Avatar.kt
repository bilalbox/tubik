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
import androidx.compose.ui.graphics.Color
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
    // transparent avatars are meant for a white background
    val background = if (images == null) MaterialTheme.colorScheme.surfaceVariant else Color.White
    Box(
        modifier
            .then(Modifier.size(AvatarSize))
            .clip(CircleShape)
            .background(background)
            .clickable(onClickLabel = channelName, onClick = onClick),
    ) {
        images?.Show(url, Modifier.fillMaxSize())
    }
}
