package com.github.libretube.shared.ui.app

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.unit.dp

private const val FadeMillis = 150
private const val FirstAlpha = 0.3f
private const val BackScale = 0.08f
private val BackShift = 24.dp

/**
 * Fades in a screen that was just opened. Android does without that if the user turned off
 * animations.
 */
@Composable
internal fun Modifier.appear(): Modifier {
    val alpha = remember { Animatable(FirstAlpha) }
    LaunchedEffect(alpha) { alpha.animateTo(1f, tween(FadeMillis)) }
    return graphicsLayer { this.alpha = alpha.value }
}

/** Moves a screen a little while the user swipes to go back. */
internal fun Modifier.followBack(progress: () -> Float): Modifier = graphicsLayer {
    val shown = progress()
    val scale = 1f - BackScale * shown
    scaleX = scale
    scaleY = scale
    translationX = BackShift.toPx() * shown
}
