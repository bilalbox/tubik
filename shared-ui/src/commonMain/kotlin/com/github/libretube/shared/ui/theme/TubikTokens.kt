@file:Suppress("MagicNumber") // Design token hex scrims and dp constants.

package com.github.libretube.shared.ui.theme

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Shapes
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp

/** Shared spacing scale across Tubik's Compose UI. */
object TubikSpacing {
    val Xs = 4.dp
    val Sm = 8.dp
    val Md = 12.dp
    val Lg = 16.dp
    val Xl = 24.dp

    /** Between the edge of a screen and everything on it. */
    val Page = 16.dp
}

/** Shared corner radii matching [TubikShapes]. */
object TubikRadii {
    val Small = 4.dp
    val Medium = 8.dp
    val Large = 12.dp
    val Sheet = 16.dp
    val Pill = 32.dp
}

/** Shared translucent scrim and track colors for media overlays. */
object TubikScrims {
    val Badge = Color(0xB3000000)
    val Caption = Color(0xBF000000)
    val OverlayEdge = Color(0xCC000000)
    val OverlayMid = Color(0x38000000)
    val TrackLight = Color(0x54FFFFFF)
    val TrackDark = Color(0x59000000)
}

/** Shared opacity levels. */
object TubikAlphas {
    const val Disabled = 0.38f
}

/** Material 3 shape scale for Tubik surfaces, cards, chips, and sheets. */
val TubikShapes =
    Shapes(
        extraSmall = RoundedCornerShape(TubikRadii.Small),
        small = RoundedCornerShape(TubikRadii.Medium),
        medium = RoundedCornerShape(TubikRadii.Large),
        large = RoundedCornerShape(TubikRadii.Sheet),
        extraLarge = RoundedCornerShape(TubikSpacing.Xl),
    )
