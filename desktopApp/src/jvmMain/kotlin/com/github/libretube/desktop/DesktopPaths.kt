package com.github.libretube.desktop

import java.nio.file.Path
import java.nio.file.Paths

/** Where Tubik keeps its database and settings on each desktop OS. */
class DesktopPaths(val dataDir: Path) {
    val database: Path
        get() = dataDir.resolve("tubik.db")

    val settings: Path
        get() = dataDir.resolve("settings.json")

    /** Kept apart from [settings], like Android's authentication preferences. */
    val authSettings: Path
        get() = dataDir.resolve("auth.json")

    companion object {
        private const val APP_NAME = "Tubik"

        fun forCurrentUser(): DesktopPaths =
            resolve(System.getProperty("os.name"), System.getProperty("user.home"), System::getenv)

        /** [env] reads environment variables; injected so each OS branch can be tested. */
        fun resolve(osName: String, home: String, env: (String) -> String?): DesktopPaths {
            val os = osName.lowercase()
            val dir =
                when {
                    os.startsWith("windows") ->
                        Paths.get(env("APPDATA") ?: "$home\\AppData\\Roaming", APP_NAME)
                    os.startsWith("mac") ->
                        Paths.get(home, "Library", "Application Support", APP_NAME)
                    else ->
                        env("XDG_DATA_HOME")
                            ?.takeIf { it.isNotBlank() }
                            ?.let { Paths.get(it, APP_NAME.lowercase()) }
                            ?: Paths.get(home, ".local", "share", APP_NAME.lowercase())
                }
            return DesktopPaths(dir)
        }
    }
}
