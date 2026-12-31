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
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp

private val AvatarSize = 36.dp

/**
 * A channel's picture.
 *
 * @param onClick opens the channel. Without it the picture isn't read out, as its name is next to
 *   it
 */
@Composable
fun Avatar(
    url: String,
    channelName: String,
    images: MediaImages?,
    onClick: (() -> Unit)?,
    modifier: Modifier = Modifier,
) {
    Box(
        modifier
            .then(Modifier.size(AvatarSize))
            .clip(CircleShape)
            .background(MaterialTheme.colorScheme.surfaceContainerHighest)
            .then(
                if (onClick == null) Modifier
                else
                    Modifier.clickable(role = Role.Button, onClick = onClick).semantics {
                        contentDescription = channelName
                    },
            ),
    ) {
        images?.Show(url, Modifier.fillMaxSize())
    }
}
