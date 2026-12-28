package com.github.libretube.desktop

import com.github.libretube.constants.PreferenceKeys
import com.github.libretube.data.settings.SettingsStore
import com.github.libretube.domain.settings.AppSettings
import com.github.libretube.downloads.DownloadLayout
import com.github.libretube.downloads.DownloadPathResolver
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.Paths
import kotlin.io.path.createDirectories

/**
 * Resolves where new desktop downloads are written.
 *
 * Preference [PreferenceKeys.DESKTOP_DOWNLOAD_LOCATION] wins when non-blank and usable (directory
 * can be created and is writable). Otherwise the OS default from [DesktopPaths.resolveDownloadRoot]
 * is used. Changing the preference affects **new** downloads only — existing files and in-flight
 * items keep their stored absolute paths; the process-scoped engine is not recreated.
 */
object DesktopDownloadRoots {
    fun effective(
        settings: SettingsStore,
        osDefault: Path,
        canUse: (Path) -> Boolean = ::isUsable,
    ): Path {
        val preferred = AppSettings.DownloadLocation.read(settings).trim()
        if (preferred.isBlank()) return osDefault
        val candidate = Paths.get(preferred)
        return if (canUse(candidate)) candidate else osDefault
    }

    fun isUsable(path: Path): Boolean =
        try {
            Files.createDirectories(path)
            Files.isDirectory(path) && Files.isWritable(path)
        } catch (_: Exception) {
            false
        }

    /** Path resolver that reads the current effective root on each new `startItem`. */
    fun pathResolver(root: () -> Path): DownloadPathResolver =
        DownloadPathResolver { type, fileName ->
            root().resolve(DownloadLayout.subdirectory(type)).createDirectories().resolve(fileName)
        }
}
