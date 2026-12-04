package com.github.libretube.desktop

import androidx.compose.ui.graphics.painter.BitmapPainter
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.graphics.toComposeImageBitmap
import java.awt.image.BufferedImage
import javax.imageio.ImageIO

/** The Tubik launcher artwork for windows and the tray; null only if the resource is missing. */
internal object DesktopAppIcon {
    private const val RESOURCE = "/tubik-icon.png"

    val image: BufferedImage? by lazy {
        DesktopAppIcon::class.java.getResourceAsStream(RESOURCE)?.use(ImageIO::read)
    }

    val painter: Painter? by lazy { image?.let { BitmapPainter(it.toComposeImageBitmap()) } }
}
