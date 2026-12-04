package com.github.libretube.desktop

import java.awt.image.BufferedImage
import java.awt.image.MultiResolutionImage
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertTrue

class DesktopAppIconTest {
    @Test
    fun `windows get the artwork at every size the OS picks from`() {
        val images = DesktopAppIcon.images

        assertEquals(DesktopAppIcon.Sizes, images.map { it.width })
        images.forEach { image ->
            assertEquals(image.width, image.height)
            // Bilinear downscaling leaves a near-zero fringe; fully opaque would mean a square
            // badge.
            assertTrue(
                image.getRGB(0, 0) ushr ALPHA_SHIFT < FAINT_ALPHA,
                "rounded corner at ${image.width}",
            )
            val center = image.getRGB(image.width / 2, image.height / 2)
            assertEquals(OPAQUE, center ushr ALPHA_SHIFT, "opaque middle at ${image.width}")
        }
    }

    @Test
    fun `the tray draws the variant that fits the display scale`() {
        val tray = assertIs<MultiResolutionImage>(DesktopAppIcon.multiResolution)

        for (pixels in listOf(16, 24, 32)) {
            val variant = tray.getResolutionVariant(pixels.toDouble(), pixels.toDouble())
            assertEquals(pixels, variant.getWidth(null), "tray slot of $pixels px")
        }
    }

    @Test
    fun `scaling halves first and lands on the asked size`() {
        val source = BufferedImage(512, 512, BufferedImage.TYPE_INT_ARGB)

        assertTrue(listOf(16, 20, 40, 256).all { scaleIcon(source, it).width == it })
    }

    private companion object {
        const val ALPHA_SHIFT = 24
        const val OPAQUE = 0xFF
        const val FAINT_ALPHA = 16
    }
}
