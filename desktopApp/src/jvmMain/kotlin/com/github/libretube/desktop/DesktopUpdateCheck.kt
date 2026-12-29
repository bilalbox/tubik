package com.github.libretube.desktop

import com.github.libretube.data.settings.SettingsStore
import com.github.libretube.domain.update.UpdateDownload
import com.github.libretube.domain.update.UpdateFile
import com.github.libretube.domain.update.UpdateRules
import com.github.libretube.domain.update.UpdateSource
import java.io.IOException
import java.nio.file.Path
import kotlin.time.Duration.Companion.milliseconds
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.longOrNull
import okhttp3.OkHttpClient

/** Parsed `desktop-update.json` from the desktop-v* release workflow (plan 036 / ADR-0006). */
data class DesktopUpdateManifest(
    val version: String,
    val tag: String,
    val downloads: Map<String, DesktopUpdateArtifact>,
)

data class DesktopUpdateArtifact(
    val url: String,
    val sha256: String,
    val size: Long = 0,
    val name: String = "",
) {
    val file: UpdateFile
        get() = UpdateFile(url, sha256, size)
}

sealed interface DesktopUpdateResult {
    data class Available(val manifest: DesktopUpdateManifest) : DesktopUpdateResult

    data object UpToDate : DesktopUpdateResult

    data class Invalid(val reason: String) : DesktopUpdateResult

    data class Failed(val error: Throwable) : DesktopUpdateResult
}

object DesktopUpdateManifests {
    const val WEBSITE_URL = "https://tubik.23p.dev"
    val SOURCE =
        UpdateSource(
            manifestUrl = "https://tubik-releases.23p.dev/desktop-update.json",
            fileHost = "tubik-releases.23p.dev",
            maxFileBytes = 512L * 1024 * 1024,
        )
    private val json = Json { ignoreUnknownKeys = true }

    fun parse(raw: String): DesktopUpdateManifest {
        val root = json.parseToJsonElement(raw).jsonObject
        val version = root.string("version") ?: error("missing version")
        val tag = root.string("tag") ?: error("missing tag")
        val downloadsObj = root["downloads"]?.jsonObject ?: error("missing downloads")
        val downloads = downloadsObj.mapValues { (_, value) ->
            val entry = value.jsonObject
            DesktopUpdateArtifact(
                url = entry.string("url") ?: error("missing url"),
                sha256 = (entry.string("sha256") ?: error("missing sha256")).lowercase(),
                size = entry["size"]?.jsonPrimitive?.longOrNull ?: 0L,
                name = entry.string("name").orEmpty(),
            )
        }
        return DesktopUpdateManifest(version = version, tag = tag, downloads = downloads)
    }

    fun isNewer(remote: String, current: String): Boolean = compareVersions(remote, current) > 0

    fun compareVersions(a: String, b: String): Int {
        val left = versionParts(a)
        val right = versionParts(b)
        val n = maxOf(left.size, right.size)
        for (i in 0 until n) {
            val d = left.getOrElse(i) { 0 } - right.getOrElse(i) { 0 }
            if (d != 0) return d
        }
        return 0
    }

    fun validate(manifest: DesktopUpdateManifest): String? =
        when {
            manifest.version.isBlank() -> "blank version"
            !manifest.tag.startsWith("desktop-v") -> "tag must start with desktop-v"
            manifest.downloads.isEmpty() -> "no downloads"
            else ->
                manifest.downloads.entries.firstNotNullOfOrNull { (os, artifact) ->
                    SOURCE.problemWith(artifact.file)?.let { "downloads.$os: $it" }
                }
        }

    fun evaluate(manifest: DesktopUpdateManifest, currentVersion: String): DesktopUpdateResult {
        val reason = validate(manifest)
        if (reason != null) return DesktopUpdateResult.Invalid(reason)
        return if (isNewer(manifest.version, currentVersion)) {
            DesktopUpdateResult.Available(manifest)
        } else {
            DesktopUpdateResult.UpToDate
        }
    }

    private fun versionParts(version: String): List<Int> =
        version.trim().removePrefix("v").split('.', '-', '+').mapNotNull { part ->
            part.takeWhile { it.isDigit() }.toIntOrNull()
        }
}

private fun JsonObject.string(key: String): String? =
    this[key]?.jsonPrimitive?.contentOrNull?.takeIf { it.isNotBlank() }

/**
 * Update checks against [DesktopUpdateManifests.SOURCE], as often as [UpdateRules] says. Never
 * installs; surfaces a banner. [UpdateDownload] fetches the manifest and the installers.
 */
@Suppress("LongParameterList") // Settings/scope/version/io/http/callback and test seams.
class DesktopUpdateChecker(
    settings: SettingsStore,
    private val scope: CoroutineScope,
    private val currentVersion: String = DesktopVersion.NAME,
    private val io: CoroutineDispatcher = Dispatchers.IO,
    http: OkHttpClient = UpdateDownload.buildHttpClient(),
    private val initialDelayMs: Long = DEFAULT_INITIAL_DELAY_MS,
    private val onAvailable: (DesktopUpdateManifest) -> Unit,
    private val onNotify: (DesktopUpdateManifest) -> Unit = {},
) {
    val rules =
        UpdateRules(
            settings = settings,
            newer = { raw ->
                val result = runCatching {
                    DesktopUpdateManifests.evaluate(
                        DesktopUpdateManifests.parse(raw),
                        currentVersion,
                    )
                }
                (result.getOrNull() as? DesktopUpdateResult.Available)?.manifest
            },
            versionOf = DesktopUpdateManifest::version,
        )
    private val download = UpdateDownload(DesktopUpdateManifests.SOURCE, http, io)
    private var job: Job? = null

    fun start() {
        if (job != null) return
        job =
            scope.launch(io) {
                rules.watch(
                    initialDelay = initialDelayMs.milliseconds,
                    check = { fetchAndEvaluate() },
                ) { manifest ->
                    onAvailable(manifest)
                    onNotify(manifest)
                }
            }
    }

    fun stop() {
        job?.cancel()
        job = null
    }

    fun setAutoUpdateEnabled(enabled: Boolean) {
        rules.autoCheckEnabled = enabled
    }

    suspend fun fetchAndEvaluate(): DesktopUpdateResult =
        withContext(io) {
            try {
                val body = download.fetchManifest()
                val manifest = DesktopUpdateManifests.parse(body)
                DesktopUpdateManifests.evaluate(manifest, currentVersion).also { result ->
                    when (result) {
                        is DesktopUpdateResult.Available -> rules.recordCheck(body)
                        DesktopUpdateResult.UpToDate -> rules.recordCheck(null)
                        is DesktopUpdateResult.Invalid,
                        is DesktopUpdateResult.Failed -> Unit
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: IOException) {
                DesktopUpdateResult.Failed(e)
            } catch (e: IllegalArgumentException) {
                DesktopUpdateResult.Failed(e)
            } catch (e: IllegalStateException) {
                DesktopUpdateResult.Failed(e)
            }
        }

    /**
     * Downloads [artifact] to [target], in a folder that is only for this. Does not install.
     * Returns null on success, or an error message.
     */
    suspend fun downloadVerified(
        artifact: DesktopUpdateArtifact,
        target: Path,
        onProgress: (bytesRead: Long, totalBytes: Long) -> Unit = { _, _ -> },
    ): String? =
        try {
            download.fetchFile(artifact.file, target.toFile(), onProgress)
            null
        } catch (e: IOException) {
            e.message ?: "download failed"
        }

    private companion object {
        const val DEFAULT_INITIAL_DELAY_MS = 5_000L
    }
}
