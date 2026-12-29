package com.github.libretube.domain.update

import java.io.File
import java.io.IOException
import java.nio.file.Files
import java.security.MessageDigest
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.async
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import okhttp3.Interceptor
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.Response
import okhttp3.ResponseBody
import okhttp3.ResponseBody.Companion.asResponseBody
import okhttp3.ResponseBody.Companion.toResponseBody
import okio.Buffer
import okio.Source
import okio.Timeout
import okio.buffer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class UpdateDownloadTest {
    private val source =
        UpdateSource(
            manifestUrl = "https://site.test/latest.json",
            fileHost = "files.test",
            maxFileBytes = 1_000L,
        )
    private val folder = Files.createTempDirectory("update-download-test").toFile()
    private val target = File(folder, "Tubik.bin")
    private val payload = "installer".toByteArray()
    private val file =
        UpdateFile("https://files.test/Tubik.bin", sha256(payload), payload.size.toLong())

    @After
    fun tearDown() {
        folder.deleteRecursively()
    }

    @Test
    fun `the manifest is read from its own host`() {
        assertEquals("{}", manifest(source) { it.answer("{}".toByteArray()) })
        assertFails("HTTPS") { manifest(source.copy(manifestUrl = "http://site.test/a")) }
        assertFails("redirect") { manifest(source) { it.answer(payload, "https://evil.test/a") } }
        // not even to where the files are
        assertFails("redirect") { manifest(source) { it.answer(payload, "https://files.test/a") } }
        assertFails("HTTP 404") { manifest(source) { it.answer(payload, code = 404) } }
    }

    @Test
    fun `a manifest without end is refused`() {
        assertFails("size limit") { manifest(source) { it.answer(ByteArray(1024 * 1024 + 1)) } }
    }

    @Test
    fun `a file is given out once it is what the manifest promised`() {
        fetch { it.answer(payload) }
        assertEquals(listOf("Tubik.bin"), files())
        assertTrue(payload.contentEquals(target.readBytes()))
    }

    @Test
    fun `progress is told along with the size`() {
        val progress = mutableListOf<Pair<Long, Long>>()
        runBlocking {
            download { it.answer(payload) }
                .fetchFile(file, target) { read, total -> progress += read to total }
        }
        assertEquals(payload.size.toLong() to payload.size.toLong(), progress.last())
    }

    @Test
    fun `nothing is left of a file that isn't what the manifest promised`() {
        val other = "INSTALLER".toByteArray()
        val error = assertFails("SHA-256 mismatch") { fetch { it.answer(other) } }
        error as ChecksumMismatchException
        assertEquals(sha256(payload) to sha256(other), error.expected to error.actual)

        assertFails("incomplete") { fetch { it.answer(payload.copyOf(4)) } }
        assertFails("size limit") { fetch { it.answer(payload + 1) } }
        assertFails("size limit") {
            fetch(file.copy(sizeBytes = 0L)) { it.answer(ByteArray(1_001)) }
        }
        assertFails("redirect") { fetch { it.answer(payload, "https://evil.test/Tubik.bin") } }
        assertFails("HTTP 500") { fetch { it.answer(payload, code = 500) } }
        assertEquals(emptyList<String>(), files())
    }

    @Test
    fun `a file that can't be an update isn't asked for`() {
        assertNull(source.problemWith(file))
        assertNull(source.problemWith(file.copy(sizeBytes = 0L, url = "https://FILES.test/a")))
        val refused =
            listOf(
                file.copy(url = "http://files.test/Tubik.bin"),
                file.copy(url = "https://evil.test/Tubik.bin"),
                file.copy(url = "https://files.test.evil.test/Tubik.bin"),
                file.copy(url = "Tubik.bin"),
                file.copy(sha256 = "abc"),
                file.copy(sizeBytes = -1L),
                file.copy(sizeBytes = 1_001L),
            )
        for (bad in refused) {
            assertFails(source.problemWith(bad)!!) { fetch(bad) { error("asked for $bad") } }
        }
    }

    @Test
    fun `what an earlier update left is deleted`() {
        File(folder, "Tubik-old.bin").writeText("old")
        File(folder, "kept").mkdir()
        fetch { it.answer(payload) }
        assertEquals(listOf("Tubik.bin", "kept"), files())
    }

    @Test
    fun `cancelling ends a stalled download, and the next one isn't disturbed`() = runBlocking {
        val stalled = CountDownLatch(1)
        val firstEnded = CountDownLatch(1)
        val bothAsked = CountDownLatch(2)
        val download = download { chain ->
            bothAsked.countDown()
            if (bothAsked.count == 1L) chain.answer(stalling(chain, stalled))
            else {
                // Were it to run beside the first one, that would delete its file at the end.
                firstEnded.await(5, TimeUnit.SECONDS)
                chain.answer(payload)
            }
        }
        val first = launch(start = CoroutineStart.UNDISPATCHED) { download.fetchFile(file, target) }
        assertTrue(stalled.await(5, TimeUnit.SECONDS))
        val second = async(start = CoroutineStart.UNDISPATCHED) { download.fetchFile(file, target) }
        assertFalse("two at once", bothAsked.await(200, TimeUnit.MILLISECONDS))
        first.cancelAndJoin()
        firstEnded.countDown()
        second.await()
        assertTrue(first.isCancelled)
        assertTrue(payload.contentEquals(target.readBytes()))
    }

    @Test
    fun `cancelling isn't reported as a failure`() {
        val stalled = CountDownLatch(1)
        val download = download { it.answer(stalling(it, stalled)) }
        assertThrows(CancellationException::class.java) {
            runBlocking {
                val job =
                    async(start = CoroutineStart.UNDISPATCHED) { download.fetchFile(file, target) }
                stalled.await(5, TimeUnit.SECONDS)
                job.cancel()
                job.await()
            }
        }
        assertEquals(emptyList<String>(), files())
    }

    @Test
    fun `only the manifest has a total time limit, so slow downloads can finish`() {
        val limits = mutableListOf<Long>()
        val download = download {
            limits += it.call().timeout().timeoutNanos()
            it.answer(payload)
        }
        runBlocking {
            download.fetchManifest()
            download.fetchFile(file, target)
        }
        assertTrue(limits[0] > 0L)
        assertEquals(0L, limits[1])
    }

    @Test
    fun `the client refuses plain HTTP`() {
        val client = UpdateDownload.buildHttpClient()
        assertFalse(client.followSslRedirects)
        val request = Request.Builder().url("http://127.0.0.1:1/").build()
        assertThrows(IOException::class.java) { client.newCall(request).execute() }
    }

    private fun manifest(
        source: UpdateSource,
        answer: (Interceptor.Chain) -> Response = { error("asked for it") },
    ) = runBlocking { download(source, answer).fetchManifest() }

    private fun fetch(file: UpdateFile = this.file, answer: (Interceptor.Chain) -> Response) =
        runBlocking {
            download(answer = answer).fetchFile(file, target)
        }

    private fun download(
        source: UpdateSource = this.source,
        answer: (Interceptor.Chain) -> Response,
    ) = UpdateDownload(source, client(answer))

    private fun client(answer: (Interceptor.Chain) -> Response): OkHttpClient =
        UpdateDownload.buildHttpClient().newBuilder().addInterceptor { answer(it) }.build()

    private fun files() = folder.list().orEmpty().sorted()

    private fun assertFails(message: String, block: () -> Unit): IOException {
        val error = assertThrows(IOException::class.java) { block() }
        assertTrue("${error.message}", message in error.message.orEmpty())
        return error
    }

    /** Says that it [stalled] once something was sent, and sends nothing more until cancelled. */
    private fun stalling(chain: Interceptor.Chain, stalled: CountDownLatch): ResponseBody =
        object : Source {
                private var hasSent = false

                override fun read(sink: Buffer, byteCount: Long): Long {
                    if (!hasSent) {
                        hasSent = true
                        sink.writeByte(1)
                        return 1L
                    }
                    stalled.countDown()
                    while (!chain.call().isCanceled()) Thread.sleep(5)
                    throw IOException("Canceled")
                }

                override fun timeout() = Timeout.NONE

                override fun close() = Unit
            }
            .buffer()
            .asResponseBody(null, -1L)

    private fun Interceptor.Chain.answer(
        bytes: ByteArray,
        url: String? = null,
        code: Int = 200,
    ) = answer(bytes.toResponseBody(null), url, code)

    private fun Interceptor.Chain.answer(
        body: ResponseBody,
        url: String? = null,
        code: Int = 200,
    ): Response =
        Response.Builder()
            .request(url?.let { Request.Builder().url(it).build() } ?: request())
            .protocol(Protocol.HTTP_1_1)
            .code(code)
            .message("")
            .body(body)
            .build()

    private fun sha256(bytes: ByteArray) =
        MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) }
}
