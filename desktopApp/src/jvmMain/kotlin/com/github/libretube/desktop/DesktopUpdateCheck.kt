package com.github.libretube.desktop

import com.github.libretube.data.settings.SettingsStore
import com.github.libretube.domain.update.UpdateRules
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.StandardCopyOption
import java.security.MessageDigest
import java.util.Locale
import java.util.concurrent.TimeUnit
import kotlin.time.Duration.Companion.milliseconds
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
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.ResponseBody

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
)

sealed interface DesktopUpdateResult {
    data class Available(val manifest: DesktopUpdateManifest) : DesktopUpdateResult

    data object UpToDate : DesktopUpdateResult

    data class Invalid(val reason: String) : DesktopUpdateResult

    data class Failed(val error: Throwable) : DesktopUpdateResult
}

object DesktopUpdateManifests {
    const val MANIFEST_URL = "https://tubik-releases.23p.dev/desktop-update.json"
    const val WEBSITE_URL = "https://tubik.23p.dev"
    const val ALLOWED_HOST = "tubik-releases.23p.dev"
    const val MAX_MANIFEST_BYTES = 1L * 1024 * 1024
    const val MAX_ARTIFACT_BYTES = 512L * 1024 * 1024
    private const val HTTP_TIMEOUT_SECONDS = 30L
    private val Sha256Hex = Regex("^[0-9a-fA-F]{64}$")
    private val json = Json { ignoreUnknownKeys = true }

    fun buildHttpClient(): OkHttpClient =
        OkHttpClient.Builder()
            .connectTimeout(HTTP_TIMEOUT_SECONDS, TimeUnit.SECONDS)
            .readTimeout(HTTP_TIMEOUT_SECONDS, TimeUnit.SECONDS)
            .callTimeout(HTTP_TIMEOUT_SECONDS, TimeUnit.SECONDS)
            .followRedirects(true)
            .followSslRedirects(false)
            .addNetworkInterceptor { chain ->
                val request = chain.request()
                if (!request.url.isHttps) {
                    throw IOException("Refusing non-HTTPS OTA request: ${request.url}")
                }
                chain.proceed(request)
            }
            .build()

    fun isAllowedUrl(url: HttpUrl): Boolean =
        url.isHttps && url.host.equals(ALLOWED_HOST, ignoreCase = true)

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

    fun isAllowedArtifactUrl(url: String): Boolean {
        val parsed = url.trim().toHttpUrlOrNull() ?: return false
        return isAllowedUrl(parsed)
    }

    fun isValidSha256(hex: String): Boolean = Sha256Hex.matches(hex.trim())

    fun validate(manifest: DesktopUpdateManifest): String? =
        when {
            manifest.version.isBlank() -> "blank version"
            !manifest.tag.startsWith("desktop-v") -> "tag must start with desktop-v"
            manifest.downloads.isEmpty() -> "no downloads"
            else ->
                manifest.downloads.entries.firstNotNullOfOrNull { (os, artifact) ->
                    when {
                        !isAllowedArtifactUrl(artifact.url) ->
                            "downloads.$os url must be HTTPS on $ALLOWED_HOST"
                        !isValidSha256(artifact.sha256) -> "downloads.$os invalid sha256"
                        else -> null
                    }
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

    fun sha256File(path: Path): String {
        val digest = MessageDigest.getInstance("SHA-256")
        Files.newInputStream(path).use { input ->
            val buffer = ByteArray(DEFAULT_BUFFER_SIZE)
            while (true) {
                val read = input.read(buffer)
                if (read <= 0) break
                digest.update(buffer, 0, read)
            }
        }
        return digest.digest().joinToString("") { byte ->
            "%02x".format(Locale.ROOT, byte)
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
 * Update checks against [DesktopUpdateManifests.MANIFEST_URL], as often as [UpdateRules] says.
 * Never installs; surfaces a banner that opens the website. Optional in-app artifact download
 * verifies SHA-256.
 */
@Suppress("LongParameterList") // Settings/scope/version/io/http/callback and test seams.
class DesktopUpdateChecker(
    settings: SettingsStore,
    private val scope: CoroutineScope,
    private val currentVersion: String = DesktopVersion.NAME,
    private val io: CoroutineDispatcher = Dispatchers.IO,
    private val http: OkHttpClient = DesktopUpdateManifests.buildHttpClient(),
    private val initialDelayMs: Long = DEFAULT_INITIAL_DELAY_MS,
    private val manifestUrl: String = DesktopUpdateManifests.MANIFEST_URL,
    private val isAllowedUrl: (HttpUrl) -> Boolean = DesktopUpdateManifests::isAllowedUrl,
    private val maxManifestBytes: Long = DesktopUpdateManifests.MAX_MANIFEST_BYTES,
    private val maxArtifactBytes: Long = DesktopUpdateManifests.MAX_ARTIFACT_BYTES,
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
                val requestUrl =
                    manifestUrl.trim().toHttpUrlOrNull()
                        ?: throw IOException("Invalid manifest URL")
                if (!isAllowedUrl(requestUrl)) {
                    throw IOException("Manifest URL host is not allowlisted")
                }
                val body =
                    http.newCall(Request.Builder().url(requestUrl).get().build()).execute().use {
                        response ->
                        if (!isAllowedUrl(response.request.url)) {
                            throw IOException("Manifest redirect target is not allowlisted")
                        }
                        if (!response.isSuccessful) {
                            throw IOException("HTTP ${response.code}")
                        }
                        readBoundedUtf8(response.body, maxManifestBytes)
                    }
                val manifest = DesktopUpdateManifests.parse(body)
                DesktopUpdateManifests.evaluate(manifest, currentVersion).also { result ->
                    when (result) {
                        is DesktopUpdateResult.Available -> rules.recordCheck(body)
                        DesktopUpdateResult.UpToDate -> rules.recordCheck(null)
                        is DesktopUpdateResult.Invalid,
                        is DesktopUpdateResult.Failed -> Unit
                    }
                }
            } catch (e: IOException) {
                DesktopUpdateResult.Failed(e)
            } catch (e: IllegalArgumentException) {
                DesktopUpdateResult.Failed(e)
            } catch (e: IllegalStateException) {
                DesktopUpdateResult.Failed(e)
            }
        }

    /**
     * Download [artifact] to [target] over HTTPS, then verify SHA-256. Does not install. Returns
     * null on success, or an error message.
     */
    suspend fun downloadVerified(
        artifact: DesktopUpdateArtifact,
        target: Path,
        onProgress: (bytesRead: Long, totalBytes: Long) -> Unit = { _, _ -> },
    ): String? =
        withContext(io) {
            val requestUrl = artifact.url.trim().toHttpUrlOrNull()
            if (requestUrl == null || !isAllowedUrl(requestUrl)) {
                return@withContext "URL host is not allowlisted"
            }
            val downloadClient = http.newBuilder().callTimeout(0, TimeUnit.MILLISECONDS).build()
            val part = target.resolveSibling("${target.fileName}.part")
            try {
                downloadClient
                    .newCall(Request.Builder().url(requestUrl).get().build())
                    .execute()
                    .use { response ->
                        if (!isAllowedUrl(response.request.url)) {
                            throw IOException("Redirect target host is not allowlisted")
                        }
                        if (!response.isSuccessful) throw IOException("HTTP ${response.code}")
                        val body = response.body
                        val contentLength = body.contentLength()
                        if (contentLength > maxArtifactBytes) {
                            throw IOException("Artifact exceeds size limit")
                        }
                        Files.createDirectories(target.parent)
                        val total = contentLength.takeIf { it > 0L } ?: artifact.size
                        copyWithProgress(
                            body.byteStream(),
                            part,
                            total,
                            maxArtifactBytes,
                            onProgress,
                        )
                    }
                val actual = DesktopUpdateManifests.sha256File(part)
                if (actual != artifact.sha256.lowercase()) {
                    throw IOException("SHA-256 mismatch")
                }
                Files.move(
                    part,
                    target,
                    StandardCopyOption.REPLACE_EXISTING,
                )
                null
            } catch (e: IOException) {
                Files.deleteIfExists(part)
                e.message ?: "download failed"
            }
        }

    private fun readBoundedUtf8(body: ResponseBody, maxBytes: Long): String {
        if (body.contentLength() > maxBytes) {
            throw IOException("Manifest exceeds size limit ($maxBytes bytes)")
        }
        val out = ByteArrayOutputStream()
        val buffer = ByteArray(DEFAULT_BUFFER_SIZE)
        var total = 0L
        body.byteStream().use { input ->
            while (true) {
                val read = input.read(buffer)
                if (read < 0) break
                total += read
                if (total > maxBytes) {
                    throw IOException("Manifest exceeds size limit ($maxBytes bytes)")
                }
                out.write(buffer, 0, read)
            }
        }
        return out.toString(Charsets.UTF_8)
    }

    private fun copyWithProgress(
        input: java.io.InputStream,
        part: Path,
        total: Long,
        maxBytes: Long,
        onProgress: (Long, Long) -> Unit,
    ) {
        var readTotal = 0L
        val buffer = ByteArray(DEFAULT_BUFFER_SIZE)
        input.use { src ->
            Files.newOutputStream(part).use { dst ->
                while (true) {
                    val read = src.read(buffer)
                    if (read < 0) break
                    readTotal += read
                    if (readTotal > maxBytes) {
                        throw IOException("Artifact exceeds size limit ($maxBytes bytes)")
                    }
                    dst.write(buffer, 0, read)
                    onProgress(readTotal, total)
                }
            }
        }
    }

    private companion object {
        const val DEFAULT_INITIAL_DELAY_MS = 5_000L
    }
}
