package com.github.libretube.downloads

import com.github.libretube.api.obj.Streams
import com.github.libretube.obj.DownloadStatus
import java.nio.file.Files
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class DefaultDownloadEngineTest {

    @Test
    fun `startItem beyond the concurrent limit enqueues and emits Paused, keeping the service up`() =
        runTest(UnconfinedTestDispatcher()) {
            val store = FakeStore()
            val listener = FakeListener()
            val engine = newEngine(backgroundScope, store, listener, maxConcurrentDownloads = 0)

            val events = mutableListOf<Pair<Int, DownloadStatus>>()
            backgroundScope.launch { engine.events.collect { events += it } }

            engine.startItem(item())
            advanceUntilIdle()

            assertTrue(
                "expected a Paused event",
                events.any { it.second is DownloadStatus.Paused },
            )
            // A queued item must not auto-resume and must not stop the service.
            assertFalse("service must stay up while an item is queued", listener.idle)
            assertTrue("running download must not start at the limit", listener.running.isEmpty())
        }

    @Test
    fun `resume at the concurrent limit reports the limit and pauses the item`() =
        runTest(UnconfinedTestDispatcher()) {
            val store = FakeStore()
            store.items[5] = item(5)
            val listener = FakeListener()
            val engine = newEngine(backgroundScope, store, listener, maxConcurrentDownloads = 0)

            val events = mutableListOf<Pair<Int, DownloadStatus>>()
            backgroundScope.launch { engine.events.collect { events += it } }

            engine.resume(5)
            advanceUntilIdle()

            assertTrue(listener.concurrentLimitReached)
            assertTrue(events.contains(5 to DownloadStatus.Paused))
            assertTrue("failed/queued item must not start", listener.running.isEmpty())
        }

    @Test
    fun `pause emits Paused and stops the service when nothing else is active`() =
        runTest(UnconfinedTestDispatcher()) {
            val store = FakeStore()
            val listener = FakeListener()
            val engine = newEngine(backgroundScope, store, listener, maxConcurrentDownloads = 6)

            val events = mutableListOf<Pair<Int, DownloadStatus>>()
            backgroundScope.launch { engine.events.collect { events += it } }

            engine.pause(9)
            advanceUntilIdle()

            assertTrue(events.contains(9 to DownloadStatus.Paused))
            assertTrue(listener.idle)
            assertFalse(engine.isDownloading(9))
        }

    @Test
    fun `stop emits Stopped, deletes the item, and stops the service`() =
        runTest(UnconfinedTestDispatcher()) {
            val store = FakeStore()
            store.items[7] = item(7)
            val listener = FakeListener()
            val engine = newEngine(backgroundScope, store, listener, maxConcurrentDownloads = 6)

            val events = mutableListOf<Pair<Int, DownloadStatus>>()
            backgroundScope.launch { engine.events.collect { events += it } }

            engine.stop(7)
            advanceUntilIdle()

            assertTrue(events.contains(7 to DownloadStatus.Stopped))
            assertTrue(listener.stopped.contains(7))
            assertEquals(listOf(7), store.deleted)
            assertNull(store.findDownloadItemById(7))
            assertTrue(listener.idle)
        }

    @Test
    fun `double resume while loadStreams is suspended launches only one download`() =
        runTest(UnconfinedTestDispatcher()) {
            val store = FakeStore()
            val downloadItem = itemWithFile(id = 1)
            store.items[1] = downloadItem
            val listener = FakeListener()
            val gate = CompletableDeferred<Streams?>()
            val streamSource = FakeStreamSource { gate.await() }
            val provider = chunkProvider { _, sink ->
                sink.writeUtf8("hello")
                DownloadProgressResult.DownloadComplete
            }
            val engine =
                newEngine(backgroundScope, store, listener, 2, streamSource) { _, _ -> provider }

            engine.resume(1)
            engine.resume(1)

            assertTrue(
                "item must be marked running before loadStreams completes",
                engine.isDownloading(1),
            )
            assertEquals(listOf("video-1"), streamSource.loadCalls)

            gate.complete(fakeStreams())
            listener.idleDeferred.await()

            assertEquals(listOf(1), listener.running)
            assertEquals(listOf(1), listener.completed)
            assertArrayEquals("hello".toByteArray(), Files.readAllBytes(downloadItem.nioPath))
            assertTrue(listener.idle)
        }

    @Test
    fun `enqueuing two items with maxConcurrentDownloads 1 while loadStreams is suspended queues the second`() =
        runTest(UnconfinedTestDispatcher()) {
            val store = FakeStore()
            val listener = FakeListener()
            val firstGate = CompletableDeferred<Streams?>()
            val streamSource = FakeStreamSource { videoId ->
                if (videoId == "video-1") firstGate.await() else fakeStreams()
            }
            val provider = chunkProvider { item, sink ->
                sink.writeUtf8("data-${item.id}")
                DownloadProgressResult.DownloadComplete
            }
            val engine =
                newEngine(backgroundScope, store, listener, 1, streamSource) { _, _ -> provider }

            val events = mutableListOf<Pair<Int, DownloadStatus>>()
            backgroundScope.launch { engine.events.collect { events += it } }

            val first = item(1)
            val second = item(2)
            engine.startItem(first)
            engine.startItem(second)

            assertEquals(listOf("video-1"), streamSource.loadCalls)
            assertTrue(engine.isDownloading(first.id))
            assertFalse(engine.isDownloading(second.id))
            assertTrue(events.contains(second.id to DownloadStatus.Paused))

            firstGate.complete(fakeStreams())
            listener.idleDeferred.await()

            assertEquals(listOf(first.id, second.id), listener.completed)
            assertArrayEquals("data-1".toByteArray(), Files.readAllBytes(first.nioPath))
            assertArrayEquals("data-2".toByteArray(), Files.readAllBytes(second.nioPath))
            assertTrue(listener.idle)
        }

    @Test
    fun `downloadFile happy path emits progress, writes bytes, completes, and starts next queued item`() =
        runTest(UnconfinedTestDispatcher()) {
            val store = FakeStore()
            val listener = FakeListener()
            val firstGate = CompletableDeferred<Streams?>()
            val streamSource = FakeStreamSource { videoId ->
                if (videoId == "video-1") firstGate.await() else fakeStreams()
            }
            val engine =
                newEngine(backgroundScope, store, listener, 1, streamSource) { _, _ ->
                    var step = 0
                    chunkProvider { _, sink ->
                        if (step++ == 0) {
                            sink.writeUtf8("hello")
                            DownloadProgressResult.Progressed(5L)
                        } else {
                            sink.writeUtf8("world")
                            DownloadProgressResult.DownloadComplete
                        }
                    }
                }

            val events = mutableListOf<Pair<Int, DownloadStatus>>()
            backgroundScope.launch { engine.events.collect { events += it } }

            val first = item(1).copy(downloadSize = 10L)
            val second = item(2).copy(downloadSize = 10L)
            engine.startItem(first)
            engine.startItem(second)

            firstGate.complete(fakeStreams())
            listener.idleDeferred.await()

            assertTrue(events.contains(first.id to DownloadStatus.Progress(5L, 5L, 10L)))
            assertTrue(events.contains(first.id to DownloadStatus.Completed))
            assertTrue(events.contains(second.id to DownloadStatus.Progress(5L, 5L, 10L)))
            assertTrue(events.contains(second.id to DownloadStatus.Completed))
            assertEquals(listOf(first.id to 5L, second.id to 5L), listener.progress)
            assertEquals(listOf(first.id, second.id), listener.completed)
            assertArrayEquals("helloworld".toByteArray(), Files.readAllBytes(first.nioPath))
            assertArrayEquals("helloworld".toByteArray(), Files.readAllBytes(second.nioPath))
            assertTrue(listener.idle)
        }

    @Test
    fun `mid-transfer pause flushes written bytes and emits Paused`() =
        runTest(UnconfinedTestDispatcher()) {
            val store = FakeStore()
            val downloadItem = itemWithFile(id = 1, downloadSize = 10L)
            store.items[1] = downloadItem
            val listener = FakeListener()
            val chunkGate = CompletableDeferred<Unit>()
            val engine =
                newEngine(
                    backgroundScope,
                    store,
                    listener,
                    1,
                    FakeStreamSource { fakeStreams() },
                ) { _, _ ->
                    chunkProvider { _, sink ->
                        sink.writeUtf8("part1")
                        chunkGate.await()
                        DownloadProgressResult.Progressed(5L)
                    }
                }

            val events = mutableListOf<Pair<Int, DownloadStatus>>()
            backgroundScope.launch { engine.events.collect { events += it } }

            engine.resume(1)
            engine.pause(1)
            chunkGate.complete(Unit)
            listener.pausedDeferred.await()

            assertTrue(events.contains(1 to DownloadStatus.Paused))
            assertTrue(listener.paused.contains(1))
            assertTrue(listener.completed.isEmpty())
            assertFalse(engine.isDownloading(1))
            assertArrayEquals("part1".toByteArray(), Files.readAllBytes(downloadItem.nioPath))
            assertTrue(listener.idle)
        }

    @Test
    fun `mid-transfer stop cancels loop, deletes item, and starts next queued download`() =
        runTest(UnconfinedTestDispatcher()) {
            val store = FakeStore()
            val listener = FakeListener()
            val chunkGate = CompletableDeferred<Unit>()
            val engine =
                newEngine(
                    backgroundScope,
                    store,
                    listener,
                    1,
                    FakeStreamSource { fakeStreams() },
                ) { downloadItem, _ ->
                    chunkProvider { _, sink ->
                        if (downloadItem.videoId == "video-1") {
                            sink.writeUtf8("part1")
                            chunkGate.await()
                            DownloadProgressResult.Progressed(5L)
                        } else {
                            sink.writeUtf8("done2")
                            DownloadProgressResult.DownloadComplete
                        }
                    }
                }

            val events = mutableListOf<Pair<Int, DownloadStatus>>()
            backgroundScope.launch { engine.events.collect { events += it } }

            val first = item(1)
            val second = item(2)
            engine.startItem(first)
            engine.startItem(second)

            engine.stop(first.id)
            chunkGate.complete(Unit)
            listener.idleDeferred.await()

            assertTrue(events.contains(first.id to DownloadStatus.Stopped))
            assertTrue(listener.stopped.contains(first.id))
            assertTrue(store.deleted.contains(first.id))
            assertEquals(listOf(second.id), listener.completed)
            assertArrayEquals("done2".toByteArray(), Files.readAllBytes(second.nioPath))
            assertTrue(listener.idle)
        }

    @Test
    fun `exception in loadStreams releases running slot and starts next queued download`() =
        runTest(UnconfinedTestDispatcher()) {
            val store = FakeStore()
            val listener = FakeListener()
            val firstGate = CompletableDeferred<Streams?>()
            val streamSource = FakeStreamSource { videoId ->
                if (videoId == "video-1") firstGate.await() else fakeStreams()
            }
            val provider = chunkProvider { _, sink ->
                sink.writeUtf8("ok")
                DownloadProgressResult.DownloadComplete
            }
            val engine =
                newEngine(backgroundScope, store, listener, 1, streamSource) { _, _ -> provider }

            val events = mutableListOf<Pair<Int, DownloadStatus>>()
            backgroundScope.launch { engine.events.collect { events += it } }

            val first = item(1)
            val second = item(2)
            engine.startItem(first)
            engine.startItem(second)

            firstGate.completeExceptionally(IllegalStateException("network down"))
            listener.idleDeferred.await()

            assertEquals(1, listener.errors.size)
            assertTrue(events.any { it.first == first.id && it.second is DownloadStatus.Error })
            assertEquals(listOf(second.id), listener.completed)
            assertArrayEquals("ok".toByteArray(), Files.readAllBytes(second.nioPath))
            assertTrue(listener.idle)
        }
}
