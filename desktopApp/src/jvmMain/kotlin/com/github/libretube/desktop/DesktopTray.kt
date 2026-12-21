package com.github.libretube.desktop

import java.awt.Color
import java.awt.Image
import java.awt.MenuItem
import java.awt.PopupMenu
import java.awt.SystemTray
import java.awt.TrayIcon
import java.awt.image.BufferedImage
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Optional AWT [SystemTray] integration. Unsupported on some Linux/WSLg setups — callers must
 * degrade to in-app notices when [install] returns false.
 */
class DesktopTray(
    private val onQuit: () -> Unit,
    private val onKeepRunningChanged: (Boolean) -> Unit = {},
    private val onShow: () -> Unit = {},
) {
    private var icon: TrayIcon? = null
    private val keepRunning = AtomicBoolean(false)

    val isInstalled: Boolean
        get() = icon != null

    val keepsRunning: Boolean
        get() = keepRunning.get()

    fun install(): Boolean {
        if (icon != null || !SystemTray.isSupported()) return icon != null
        return runCatching { addTrayIcon() }.isSuccess
    }

    fun notify(title: String, message: String) {
        val trayIcon = icon ?: return
        val _ = runCatching { trayIcon.displayMessage(title, message, TrayIcon.MessageType.INFO) }
    }

    fun dispose() {
        val trayIcon = icon ?: return
        val _ = runCatching { SystemTray.getSystemTray().remove(trayIcon) }
        icon = null
    }

    private fun addTrayIcon() {
        val tray = SystemTray.getSystemTray()
        val popup =
            PopupMenu().apply {
                add(
                    MenuItem("Open Tubik").also { item -> item.addActionListener { onShow() } },
                )
                add(
                    MenuItem("Keep running in background").also { item ->
                        item.addActionListener {
                            val next = !keepRunning.get()
                            keepRunning.set(next)
                            item.label =
                                if (next) "Running in background ✓"
                                else "Keep running in background"
                            onKeepRunningChanged(next)
                        }
                    },
                )
                add(
                    MenuItem("Quit Tubik").also { item ->
                        item.addActionListener {
                            dispose()
                            onQuit()
                        }
                    },
                )
            }
        val trayIcon =
            TrayIcon(trayImage(), "Tubik", popup).apply {
                isImageAutoSize = true
                toolTip = "Tubik"
                addActionListener { onShow() }
            }
        tray.add(trayIcon)
        icon = trayIcon
    }

    private companion object {
        const val ICON_SIZE = 16
        val BrandRed: Color = Color.decode("#E04157")

        fun trayImage(): Image = DesktopAppIcon.multiResolution ?: fallbackDot()

        private fun fallbackDot(): Image {
            val image = BufferedImage(ICON_SIZE, ICON_SIZE, BufferedImage.TYPE_INT_ARGB)
            val g = image.createGraphics()
            g.color = BrandRed
            val inset = 1
            g.fillOval(inset, inset, ICON_SIZE - inset * 2, ICON_SIZE - inset * 2)
            g.dispose()
            return image
        }
    }
}
