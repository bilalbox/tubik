package com.github.libretube.domain.update

import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.security.MessageDigest
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import okhttp3.Call
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response

/** Where an app gets its updates from. Each app has a release line of its own (ADR-0006). */
data class UpdateSource(
    val manifestUrl: String,
    /** The only host that a manifest may send the app to for a file. */
    val fileHost: String,
    val maxFileBytes: Long,
) {
    /** Why [file], which a manifest offers, can't be an update; null if it can. */
    fun problemWith(file: UpdateFile): String? =
        when {
            file.url.trim().toHttpUrlOrNull()?.isOn(fileHost) != true ->
                "The file has to come over HTTPS from $fileHost"
            !Sha256Hex.matches(file.sha256.trim()) -> "Invalid SHA-256 digest"
            file.sizeBytes < 0L -> "Invalid negative size"
            file.sizeBytes > maxFileBytes -> "The file exceeds the size limit ($maxFileBytes bytes)"
            else -> null
        }

    private companion object {
        val Sha256Hex = Regex("^[0-9a-fA-F]{64}$")
    }
}

/** A file that a manifest offers. [sizeBytes] is 0 if the manifest doesn't tell. */
data class UpdateFile(val url: String, val sha256: String, val sizeBytes: Long = 0L)

class ChecksumMismatchException(val expected: String, val actual: String) :
    IOException("SHA-256 mismatch")

/**
 * Fetches the manifest and the files of [source], and gives out a file only if it is the one that
 * the manifest promised. What the manifest says, and how a file is installed, is up to the app.
 *
 * Everything here throws an [IOException] when it fails, and stops when it is cancelled.
 */
class UpdateDownload(
    private val source: UpdateSource,
    http: OkHttpClient = buildHttpClient(),
    private val io: CoroutineDispatcher = Dispatchers.IO,
) {
    private val manifestClient = http

    /** Without a total time limit, which slow connections would hit; stalls still time out. */
    private val fileClient by lazy {
        http.newBuilder().callTimeout(0L, TimeUnit.SECONDS).build()
    }

    /** One that was cancelled has to be out of the way before the next one writes its file. */
    private val downloading = Mutex()

    suspend fun fetchManifest(): String =
        withContext(io) {
            val host = source.manifestUrl.toHttpUrlOrNull()?.host.orEmpty()
            manifestClient.read(source.manifestUrl, host) { call, response ->
                val text = ByteArrayOutputStream()
                call.copy(response.body.byteStream(), text, MaxManifestBytes)
                text.toString(Charsets.UTF_8.name())
            }
        }

    /**
     * Downloads [file] to [target]. The folder of [target] is for this alone: whatever an earlier
     * update left there is deleted.
     */
    suspend fun fetchFile(
        file: UpdateFile,
        target: File,
        onProgress: (bytesRead: Long, totalBytes: Long) -> Unit = { _, _ -> },
    ) = downloading.withLock {
        withContext(io) {
            source.problemWith(file)?.let { throw IOException(it) }
            val part = File("${target.path}.part")
            val folder = requireNotNull(target.absoluteFile.parentFile)
            clear(folder)
            Files.createDirectories(folder.toPath())
            try {
                fileClient.read(file.url, source.fileHost) { call, response ->
                    part.outputStream().use { call.copyFile(response, file, it, onProgress) }
                }
                val expected = file.sha256.trim().lowercase()
                val actual = sha256(part)
                if (actual != expected) throw ChecksumMismatchException(expected, actual)
                currentCoroutineContext().ensureActive()
                Files.move(part.toPath(), target.toPath(), StandardCopyOption.REPLACE_EXISTING)
            } finally {
                part.delete()
            }
        }
        Unit
    }

    /** Deletes the files in [folder], as far as they aren't in use. */
    fun clear(folder: File) {
        folder.listFiles()?.filter(File::isFile)?.forEach(File::delete)
    }

    private fun Call.copyFile(
        response: Response,
        file: UpdateFile,
        output: OutputStream,
        onProgress: (Long, Long) -> Unit,
    ) {
        val promised = file.sizeBytes.takeIf { it > 0L }
        val total = response.body.contentLength().takeIf { it > 0L } ?: file.sizeBytes
        val limit = promised ?: source.maxFileBytes
        val size = copy(response.body.byteStream(), output, limit) { onProgress(it, total) }
        if (promised != null && size != promised) {
            throw IOException("The file is incomplete: $size of $promised bytes")
        }
    }

    companion object {
        private const val MaxManifestBytes = 1L * 1024 * 1024
        private const val BufferBytes = 64 * 1024
        private const val ConnectTimeoutSeconds = 15L
        private const val ReadTimeoutSeconds = 60L
        private const val CallTimeoutSeconds = 300L

        /** A client that refuses anything but HTTPS, redirects included. */
        fun buildHttpClient(): OkHttpClient =
            OkHttpClient.Builder()
                .connectTimeout(ConnectTimeoutSeconds, TimeUnit.SECONDS)
                .readTimeout(ReadTimeoutSeconds, TimeUnit.SECONDS)
                .callTimeout(CallTimeoutSeconds, TimeUnit.SECONDS)
                .followRedirects(true)
                .followSslRedirects(false)
                .addNetworkInterceptor { chain ->
                    val url = chain.request().url
                    if (!url.isHttps) throw IOException("Refusing non-HTTPS request: $url")
                    chain.proceed(chain.request())
                }
                .build()

        /** Reads what [url] answers. Both it and where it redirects to have to be on [host]. */
        private suspend fun <T> OkHttpClient.read(
            url: String,
            host: String,
            read: (Call, Response) -> T,
        ): T {
            val address = url.trim().toHttpUrlOrNull()
            if (address?.isOn(host) != true) throw IOException("Not an HTTPS address: $url")
            val call = newCall(Request.Builder().url(address).build())
            return suspendCancellableCoroutine { continuation ->
                continuation.invokeOnCancellation { call.cancel() }
                val result = runCatching {
                    call.execute().use { response ->
                        problemWith(response, host)?.let { throw IOException(it) }
                        read(call, response)
                    }
                }
                continuation.resumeWith(result)
            }
        }

        private fun problemWith(response: Response, host: String): String? {
            val url = response.request.url
            return when {
                !url.isOn(host) -> "Refused redirect to $url"
                !response.isSuccessful -> "HTTP ${response.code}"
                else -> null
            }
        }

        /** @return how many bytes there were, which can't be more than [limit] */
        private fun Call.copy(
            input: InputStream,
            output: OutputStream,
            limit: Long,
            onProgress: (Long) -> Unit = {},
        ): Long {
            val buffer = ByteArray(BufferBytes)
            var total = 0L
            while (true) {
                val count = input.read(buffer)
                if (count < 0) return total
                if (isCanceled()) throw IOException("Canceled")
                total += count
                if (total > limit) throw IOException("Exceeds the size limit ($limit bytes)")
                output.write(buffer, 0, count)
                onProgress(total)
            }
        }

        private fun sha256(file: File): String {
            val digest = MessageDigest.getInstance("SHA-256")
            file.inputStream().use { input ->
                val buffer = ByteArray(BufferBytes)
                while (true) {
                    val count = input.read(buffer)
                    if (count < 0) break
                    digest.update(buffer, 0, count)
                }
            }
            return digest.digest().joinToString("") { "%02x".format(it) }
        }
    }
}

private fun HttpUrl.isOn(host: String) = isHttps && this.host.equals(host, ignoreCase = true)
