package com.github.libretube.shared.ui.browse

import androidx.compose.ui.test.assertContentDescriptionEquals
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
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
import com.github.libretube.shared.ui.theme.TubikTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Rule
import org.junit.Test

class TubikIconKeyTest {
    @get:Rule val compose = createComposeRule()

    @Test
    fun `every icon key maps to a shared drawable`() {
        val expected =
            mapOf(
                TubikIconKey.BACK to Res.drawable.ic_arrow_back,
                TubikIconKey.CLOSE to Res.drawable.ic_close,
                TubikIconKey.PLAY to Res.drawable.ic_play,
                TubikIconKey.PAUSE to Res.drawable.ic_pause,
                TubikIconKey.RESTART to Res.drawable.ic_restart,
                TubikIconKey.OPEN_IN_WINDOW to Res.drawable.ic_open,
                TubikIconKey.THEATER_ON to Res.drawable.ic_resize_mode_fill,
                TubikIconKey.THEATER_OFF to Res.drawable.ic_resize_mode_fit,
                TubikIconKey.VOLUME_OFF to Res.drawable.ic_volume_off,
                TubikIconKey.REFRESH to Res.drawable.ic_refresh,
            )
        assertEquals(TubikIconKey.entries.toSet(), expected.keys)
        expected.forEach { (key, drawable) -> assertSame(drawable, key.drawable()) }
    }

    @Test
    fun `TubikIcon renders the content description`() {
        compose.setContent {
            TubikTheme(darkTheme = false) {
                TubikIcon(TubikIconKey.REFRESH, contentDescription = "Refresh feed")
            }
        }
        compose
            .onNodeWithContentDescription("Refresh feed")
            .assertContentDescriptionEquals("Refresh feed")
    }
}
