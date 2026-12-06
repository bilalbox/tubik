package com.github.libretube.desktop

import androidx.compose.ui.graphics.painter.BitmapPainter
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.graphics.toComposeImageBitmap
import java.awt.Image
import java.awt.RenderingHints
import java.awt.Window
import java.awt.image.BaseMultiResolutionImage
import java.awt.image.BufferedImage
import javax.imageio.ImageIO

/** The Tubik launcher artwork for windows and the tray; null only if the resource is missing. */
internal object DesktopAppIcon {
    private const val RESOURCE = "/tubik-icon.png"

    /** What Windows and Linux pick from for title bars, the taskbar and Alt+Tab at any scale. */
    val Sizes = listOf(16, 20, 24, 32, 40, 48, 64, 128, 256)

    val image: BufferedImage? by lazy {
        DesktopAppIcon::class.java.getResourceAsStream(RESOURCE)?.use(ImageIO::read)
    }

    val painter: Painter? by lazy { image?.let { BitmapPainter(it.toComposeImageBitmap()) } }

    val images: List<BufferedImage> by lazy {
        image?.let { art -> Sizes.map { scaleIcon(art, it) } }.orEmpty()
    }

    /**
     * For the tray, whose slot is measured in device pixels: the tray draws the variant that fits
     * the display scale instead of stretching one image with a blocky filter.
     */
    @Suppress("SpreadOperator") // BaseMultiResolutionImage only takes a vararg.
    val multiResolution: Image? by lazy {
        images.takeIf { it.isNotEmpty() }?.let { BaseMultiResolutionImage(*it.toTypedArray()) }
    }

    /**
     * Compose renders [painter] once at a fixed size, which the OS then stretches on scaled
     * displays; every size lets it pick a sharp one.
     */
    fun applyTo(window: Window, iconImages: List<BufferedImage> = images) {
        if (iconImages.isNotEmpty()) window.iconImages = iconImages
    }
}

/** Halves while it can so that small sizes keep their detail, then scales to [size]. */
internal fun scaleIcon(source: BufferedImage, size: Int): BufferedImage {
    var current = source
    while (current.width / 2 >= size) current = resize(current, current.width / 2)
    return if (current.width == size) current else resize(current, size)
}

private fun resize(source: BufferedImage, size: Int): BufferedImage {
    val out = BufferedImage(size, size, BufferedImage.TYPE_INT_ARGB)
    val g = out.createGraphics()
    g.setRenderingHint(
        RenderingHints.KEY_INTERPOLATION,
        RenderingHints.VALUE_INTERPOLATION_BILINEAR,
    )
    g.setRenderingHint(RenderingHints.KEY_RENDERING, RenderingHints.VALUE_RENDER_QUALITY)
    g.drawImage(source, 0, 0, size, size, null)
    g.dispose()
    return out
}
