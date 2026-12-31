package com.github.libretube.shared.ui.browse

import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import com.github.libretube.shared.ui.resources.Res
import com.github.libretube.shared.ui.resources.ic_arrow_back
import com.github.libretube.shared.ui.resources.ic_close
import com.github.libretube.shared.ui.resources.ic_open
import com.github.libretube.shared.ui.resources.ic_pause
import com.github.libretube.shared.ui.resources.ic_play
import com.github.libretube.shared.ui.resources.ic_refresh
import com.github.libretube.shared.ui.resources.ic_resize_mode_fill
import com.github.libretube.shared.ui.resources.ic_resize_mode_fit
import com.github.libretube.shared.ui.resources.ic_restart
import com.github.libretube.shared.ui.resources.ic_volume_off
import org.jetbrains.compose.resources.DrawableResource
import org.jetbrains.compose.resources.painterResource

/** Shared vector icon keys usable from modules where `:shared-ui`'s `Res` is internal. */
enum class TubikIconKey {
    BACK,
    CLOSE,
    PLAY,
    PAUSE,
    RESTART,
    OPEN_IN_WINDOW,
    THEATER_ON,
    THEATER_OFF,
    VOLUME_OFF,
    REFRESH,
}

@Composable
fun TubikIcon(icon: TubikIconKey, contentDescription: String?, modifier: Modifier = Modifier) {
    Icon(painterResource(icon.drawable()), contentDescription, modifier)
}

internal fun TubikIconKey.drawable(): DrawableResource =
    when (this) {
        TubikIconKey.BACK -> Res.drawable.ic_arrow_back
        TubikIconKey.CLOSE -> Res.drawable.ic_close
        TubikIconKey.PLAY -> Res.drawable.ic_play
        TubikIconKey.PAUSE -> Res.drawable.ic_pause
        TubikIconKey.RESTART -> Res.drawable.ic_restart
        TubikIconKey.OPEN_IN_WINDOW -> Res.drawable.ic_open
        TubikIconKey.THEATER_ON -> Res.drawable.ic_resize_mode_fill
        TubikIconKey.THEATER_OFF -> Res.drawable.ic_resize_mode_fit
        TubikIconKey.VOLUME_OFF -> Res.drawable.ic_volume_off
        TubikIconKey.REFRESH -> Res.drawable.ic_refresh
    }
