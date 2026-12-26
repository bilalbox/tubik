package com.github.libretube.desktop

import com.github.libretube.constants.PreferenceKeys
import com.github.libretube.data.settings.SettingsStore

/** Whether an automatic desktop update check should post a tray notification for [version]. */
internal fun shouldNotifyDesktopUpdate(settings: SettingsStore, version: String): Boolean {
    if (!settings.getBoolean(PreferenceKeys.UPDATE_NOTIFICATIONS_ENABLED, true)) return false
    return settings.getString(PreferenceKeys.LAST_NOTIFIED_DESKTOP_UPDATE_VERSION, "") != version
}

internal fun markDesktopUpdateNotified(settings: SettingsStore, version: String) {
    settings.putString(PreferenceKeys.LAST_NOTIFIED_DESKTOP_UPDATE_VERSION, version)
}

internal fun announceDesktopUpdate(
    tray: DesktopTray?,
    manifest: DesktopUpdateManifest,
    settings: SettingsStore,
) {
    if (!shouldNotifyDesktopUpdate(settings, manifest.version)) return
    if (tray?.isInstalled == true) {
        tray.notify("Tubik update", "Tubik Desktop ${manifest.version} is available")
        markDesktopUpdateNotified(settings, manifest.version)
    }
}
