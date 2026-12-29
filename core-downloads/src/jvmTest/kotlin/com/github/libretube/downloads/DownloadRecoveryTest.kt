package com.github.libretube.downloads

import com.github.libretube.api.obj.Streams
import java.nio.file.Files
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Downloads whose partial file or stream URLs are gone, and requests that start nothing. */
@OptIn(ExperimentalCoroutinesApi::class)
class DownloadRecoveryTest {
    @Test
    fun `resuming a download whose partial file was deleted starts it over`() =
        runTest(UnconfinedTestDispatcher()) {
            val store = FakeStore()
            val gone = itemWithFile(id = 1, downloadSize = 5L)
            gone.currentDownloadPositionMillis = 30_000L
            gone.sabrNextSegmentNumber = 7L
            Files.delete(gone.nioPath)
            store.items[1] = gone
            val listener = FakeListener()
            var progressSeen: Pair<Long?, Long?>? = null
            val engine =
                newEngine(
                    backgroundScope,
                    store,
                    listener,
                    1,
                    FakeStreamSource { fakeStreams() },
                ) { _, _ ->
                    chunkProvider { item, sink ->
                        progressSeen =
                            item.currentDownloadPositionMillis to item.sabrNextSegmentNumber
                        sink.writeUtf8("hello")
                        DownloadProgressResult.DownloadComplete
                    }
                }

            engine.resumeAll()
            listener.idleDeferred.await()

            assertEquals(listOf(1), listener.completed)
            assertEquals(null to null, progressSeen)
            assertArrayEquals("hello".toByteArray(), Files.readAllBytes(gone.nioPath))
        }

    @Test
    fun `a download whose folder is gone fails and frees its slot for the next one`() =
        runTest(UnconfinedTestDispatcher()) {
            val store = FakeStore()
            store.items[1] = item(1).copy(path = "$tempDir/missing-folder/file-1")
            store.items[2] = itemWithFile(id = 2)
            val listener = FakeListener()
            val engine =
                newEngine(
                    backgroundScope,
                    store,
                    listener,
                    1,
                    FakeStreamSource { fakeStreams() },
                ) { _, _ ->
                    chunkProvider { _, sink ->
                        sink.writeUtf8("ok")
                        DownloadProgressResult.DownloadComplete
                    }
                }

            engine.resumeAll()
            listener.idleDeferred.await()

            assertEquals(listOf(1), listener.failed)
            assertEquals(1, listener.errors.size)
            assertEquals(listOf(2), listener.completed)
            assertFalse(engine.isDownloading(1))
        }

    @Test
    fun `expired stream URLs are renewed once and the download continues`() =
        runTest(UnconfinedTestDispatcher()) {
            val store = FakeStore()
            val partial = itemWithFile(id = 1)
            store.items[1] = partial
            val listener = FakeListener()
            val streamSource = FakeStreamSource { fakeStreams() }
            var providers = 0
            val engine =
                newEngine(backgroundScope, store, listener, 1, streamSource) { _, _ ->
                    val isExpired = providers++ == 0
                    chunkProvider { _, sink ->
                        if (isExpired) {
                            DownloadProgressResult.Failed
                        } else {
                            sink.writeUtf8("fresh")
                            DownloadProgressResult.DownloadComplete
                        }
                    }
                }

            engine.resume(1)
            listener.idleDeferred.await()

            assertEquals(listOf("video-1"), streamSource.invalidated)
            assertEquals(listOf("video-1", "video-1"), streamSource.loadCalls)
            assertEquals(listOf(1), listener.completed)
            assertTrue(listener.failed.isEmpty())
            assertArrayEquals("fresh".toByteArray(), Files.readAllBytes(partial.nioPath))
        }

    @Test
    fun `a download gets several fresh URLs, as YouTube limits some of them`() =
        runTest(UnconfinedTestDispatcher()) {
            val store = FakeStore()
            store.items[1] = itemWithFile(id = 1)
            val listener = FakeListener()
            val streamSource = FakeStreamSource { fakeStreams() }
            var providers = 0
            val engine =
                newEngine(backgroundScope, store, listener, 1, streamSource) { _, _ ->
                    val isLimited = providers++ < 3
                    chunkProvider { _, _ ->
                        if (isLimited) DownloadProgressResult.Failed
                        else DownloadProgressResult.DownloadComplete
                    }
                }

            engine.resume(1)
            listener.idleDeferred.await()

            assertEquals(listOf(1), listener.completed)
            assertTrue(listener.failed.isEmpty())
        }

    @Test
    fun `a download that still fails with fresh URLs stops instead of renewing forever`() =
        runTest(UnconfinedTestDispatcher()) {
            val store = FakeStore()
            store.items[1] = itemWithFile(id = 1)
            val listener = FakeListener()
            val streamSource = FakeStreamSource { fakeStreams() }
            val engine =
                newEngine(backgroundScope, store, listener, 1, streamSource) { _, _ ->
                    chunkProvider { _, _ -> DownloadProgressResult.Failed }
                }

            engine.resume(1)
            listener.idleDeferred.await()

            assertEquals(4, streamSource.loadCalls.size)
            assertEquals(listOf(1), listener.failed)
            assertFalse(engine.isDownloading(1))
        }

    @Test
    fun `stopIfIdle reports idle only while nothing runs or waits`() =
        runTest(UnconfinedTestDispatcher()) {
            val store = FakeStore()
            store.items[1] = itemWithFile(id = 1)
            val listener = FakeListener()
            val gate = CompletableDeferred<Streams?>()
            val engine =
                newEngine(backgroundScope, store, listener, 1, FakeStreamSource { gate.await() })

            engine.resume(1)
            engine.stopIfIdle()
            assertFalse(listener.idle)

            gate.complete(null)
            listener.idleDeferred.await()
            listener.idle = false
            engine.stopIfIdle()
            assertTrue(listener.idle)
        }
}
