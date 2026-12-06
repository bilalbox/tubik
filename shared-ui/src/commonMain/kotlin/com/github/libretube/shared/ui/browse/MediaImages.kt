package com.github.libretube.shared.ui.browse

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.ContentScale
import coil3.ImageLoader
import coil3.compose.AsyncImage
import coil3.compose.LocalPlatformContext
import coil3.request.CachePolicy
import coil3.request.ImageRequest
import coil3.request.crossfade

/** How thumbnails and avatars are loaded; null in previews and tests, which show none. */
class MediaImages(
    private val loader: ImageLoader,
    /** False in data saver mode, where only images that are already cached are shown. */
    private val mayDownload: () -> Boolean,
) {
    @Composable
    internal fun Show(url: String, modifier: Modifier = Modifier) {
        val policy = if (mayDownload()) CachePolicy.ENABLED else CachePolicy.DISABLED
        val context = LocalPlatformContext.current
        val request =
            remember(url, policy, context) {
                ImageRequest.Builder(context)
                    .data(url)
                    .networkCachePolicy(policy)
                    .crossfade(true)
                    .build()
            }
        AsyncImage(
            model = request,
            // the title next to it says the same
            contentDescription = null,
            imageLoader = loader,
            modifier = modifier,
            contentScale = ContentScale.Crop,
        )
    }
}
