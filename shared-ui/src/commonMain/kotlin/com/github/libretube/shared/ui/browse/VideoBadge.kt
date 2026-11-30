package com.github.libretube.shared.ui.browse

import androidx.compose.runtime.Composable
import com.github.libretube.api.obj.StreamItem
import com.github.libretube.shared.ui.resources.Res
import com.github.libretube.shared.ui.resources.live
import com.github.libretube.shared.ui.resources.upcoming
import com.github.libretube.shared.ui.resources.yt_shorts
import org.jetbrains.compose.resources.stringResource

/** What the thumbnail of a video says about its length, or null if nothing is known. */
@Composable
internal fun videoBadge(item: StreamItem): String? {
    val duration = item.duration
    return when {
        duration == null -> null
        item.isShort -> stringResource(Res.string.yt_shorts)
        duration < 0 -> stringResource(Res.string.live)
        item.isUpcoming -> stringResource(Res.string.upcoming)
        else -> formatDuration(duration)
    }
}
