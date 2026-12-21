package com.github.libretube.desktop

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import java.io.IOException
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.Paths
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

internal data class SelectedDesktopArtifact(
    val key: String,
    val artifact: DesktopUpdateArtifact,
)

internal sealed interface DesktopUpdateUiState {
    data object Hidden : DesktopUpdateUiState

    data class Prompt(
        val manifest: DesktopUpdateManifest,
        val selected: SelectedDesktopArtifact,
    ) : DesktopUpdateUiState

    data class Downloading(
        val manifest: DesktopUpdateManifest,
        val selected: SelectedDesktopArtifact,
        val bytesRead: Long,
        val totalBytes: Long,
    ) : DesktopUpdateUiState

    data class Error(
        val manifest: DesktopUpdateManifest,
        val selected: SelectedDesktopArtifact,
        val message: String,
    ) : DesktopUpdateUiState
}

internal object DesktopUpdateInstaller {
    fun selectArtifact(
        manifest: DesktopUpdateManifest,
        osName: String = System.getProperty("os.name").orEmpty(),
        osArch: String = System.getProperty("os.arch").orEmpty(),
        isDebDistro: Boolean = defaultIsDebDistro(),
    ): SelectedDesktopArtifact? {
        val os = osName.lowercase()
        val arch = osArch.lowercase()
        val preferredKeys =
            when {
                os.contains("win") -> listOf("windows-msi", "windows-zip")
                os.contains("mac") ->
                    if (arch.contains("aarch64") || arch.contains("arm64")) {
                        listOf("macos-arm64", "macos-x64")
                    } else {
                        listOf("macos-x64", "macos-arm64")
                    }
                isDebDistro -> listOf("linux-deb", "linux-tar")
                else -> listOf("linux-tar", "linux-deb")
            }
        val key = preferredKeys.firstOrNull { it in manifest.downloads } ?: return null
        return SelectedDesktopArtifact(key, manifest.downloads.getValue(key))
    }

    fun installCommand(key: String, artifactPath: Path): List<String> {
        val abs = artifactPath.toAbsolutePath().toString()
        return when (key) {
            "windows-msi" -> listOf("msiexec", "/i", abs)
            "windows-zip" -> listOf("explorer.exe", "/select,$abs")
            "macos-arm64",
            "macos-x64" -> listOf("open", abs)
            else -> listOf("xdg-open", abs)
        }
    }

    fun shouldExitAfterLaunch(key: String): Boolean = key == "windows-msi"

    private val SafeFileName = Regex("^[A-Za-z0-9._-]+$")
    private val UnsafeVersionChars = Regex("[^A-Za-z0-9._-]")
    private val ExpectedExtensions =
        mapOf(
            "windows-msi" to ".msi",
            "windows-zip" to ".zip",
            "macos-arm64" to ".dmg",
            "macos-x64" to ".dmg",
            "linux-deb" to ".deb",
            "linux-tar" to ".tar.gz",
        )

    fun expectedExtension(key: String): String =
        ExpectedExtensions[key] ?: throw IllegalArgumentException("Unsupported artifact key: $key")

    fun artifactFileName(selected: SelectedDesktopArtifact, version: String): String {
        val expectedExt = expectedExtension(selected.key)
        val candidate =
            selected.artifact.name.takeIf { it.isNotBlank() }
                ?: selected.artifact.url
                    .substringAfterLast('/')
                    .substringBefore('?')
                    .substringBefore('#')
                    .takeIf { it.isNotBlank() }
        if (candidate != null && isSafeFileName(candidate, expectedExt)) {
            return candidate
        }
        val safeVersion =
            version.replace(UnsafeVersionChars, "_").replace("..", "_").trimStart('.').ifBlank {
                "update"
            }
        return "Tubik-$safeVersion-${selected.key}$expectedExt"
    }

    fun confineToDir(updatesDir: Path, target: Path): Path {
        val base = updatesDir.normalize()
        val resolved = target.normalize()
        require(resolved.startsWith(base) && resolved != base) {
            "Update target escapes updates directory: $resolved"
        }
        return resolved
    }

    private fun isSafeFileName(candidate: String, expectedExt: String): Boolean =
        SafeFileName.matches(candidate) &&
            !candidate.startsWith('.') &&
            !candidate.contains("..") &&
            candidate.endsWith(expectedExt)

    private fun defaultIsDebDistro(): Boolean =
        Files.exists(Paths.get("/etc/debian_version")) || Files.exists(Paths.get("/usr/bin/dpkg"))
}

/** Coordinates in-app desktop update prompt, SHA-256 verified download, and installer handoff. */
@Suppress("LongParameterList") // Scope/checker/paths/io/callbacks are independent ports.
internal class DesktopUpdateController(
    private val scope: CoroutineScope,
    private val updateChecker: DesktopUpdateChecker,
    private val updatesDir: Path,
    private val openWebsite: () -> Unit,
    private val onNotice: (String) -> Unit,
    private val io: CoroutineDispatcher = Dispatchers.IO,
    private val launchProcess: (List<String>) -> Unit = { cmd ->
        ProcessBuilder(cmd).start()
    },
    private val onExitForInstall: () -> Unit = { System.exit(0) },
) {
    var state by mutableStateOf<DesktopUpdateUiState>(DesktopUpdateUiState.Hidden)
        private set

    private var downloadJob: Job? = null

    fun present(manifest: DesktopUpdateManifest) {
        val selected = DesktopUpdateInstaller.selectArtifact(manifest)
        if (selected == null) {
            onNotice("Tubik Desktop ${manifest.version} is available")
            openWebsite()
            return
        }
        state = DesktopUpdateUiState.Prompt(manifest, selected)
    }

    /** Selects the platform artifact and immediately begins verified download + install. */
    fun downloadAndInstall(manifest: DesktopUpdateManifest) {
        val selected = DesktopUpdateInstaller.selectArtifact(manifest)
        if (selected == null) {
            onNotice("Tubik Desktop ${manifest.version} is available")
            openWebsite()
            return
        }
        state = DesktopUpdateUiState.Prompt(manifest, selected)
        downloadAndInstall()
    }

    fun downloadAndInstall() {
        val (manifest, selected) =
            when (val current = state) {
                is DesktopUpdateUiState.Prompt -> current.manifest to current.selected
                is DesktopUpdateUiState.Error -> current.manifest to current.selected
                else -> return
            }
        downloadJob?.cancel()
        val target =
            DesktopUpdateInstaller.confineToDir(
                updatesDir,
                updatesDir.resolve(
                    DesktopUpdateInstaller.artifactFileName(selected, manifest.version),
                ),
            )
        state = DesktopUpdateUiState.Downloading(manifest, selected, 0L, selected.artifact.size)
        downloadJob = scope.launch {
            val error =
                updateChecker.downloadVerified(selected.artifact, target) { read, total ->
                    scope.launch {
                        if (state is DesktopUpdateUiState.Downloading) {
                            state =
                                DesktopUpdateUiState.Downloading(
                                    manifest,
                                    selected,
                                    read,
                                    total,
                                )
                        }
                    }
                }
            if (error != null) {
                state = DesktopUpdateUiState.Error(manifest, selected, error)
                return@launch
            }
            launchInstaller(manifest, selected, target)
        }
    }

    private suspend fun launchInstaller(
        manifest: DesktopUpdateManifest,
        selected: SelectedDesktopArtifact,
        target: Path,
    ) {
        val safeTarget = DesktopUpdateInstaller.confineToDir(updatesDir, target)
        val cmd = DesktopUpdateInstaller.installCommand(selected.key, safeTarget)
        val launched =
            withContext(io) {
                runCatching { launchProcess(cmd) }
                    .onFailure {
                        if (it is IOException) Unit
                    }
            }
        launched
            .onSuccess {
                state = DesktopUpdateUiState.Hidden
                if (DesktopUpdateInstaller.shouldExitAfterLaunch(selected.key)) {
                    onExitForInstall()
                } else {
                    onNotice("Opened installer for Tubik Desktop ${manifest.version}")
                }
            }
            .onFailure { err ->
                state =
                    DesktopUpdateUiState.Error(
                        manifest,
                        selected,
                        err.message ?: "Could not launch installer",
                    )
            }
    }

    fun openWebsiteAndDismiss() {
        dismiss()
        openWebsite()
    }

    fun dismiss() {
        downloadJob?.cancel()
        downloadJob = null
        state = DesktopUpdateUiState.Hidden
    }
}
