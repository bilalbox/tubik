package com.github.libretube.downloads

import com.github.libretube.api.obj.Streams
import com.github.libretube.db.obj.DownloadItem
import com.github.libretube.enums.FileType
import com.github.libretube.obj.DownloadStatus
import com.github.libretube.player.StreamTransportContext
import java.nio.file.Files
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class DefaultDownloadEngineTest {

    private val tempDir = Files.createTempDirectory("download-engine-test")

    private fun item(id: Int = 0) =
        DownloadItem(
            id = id,
            type = FileType.AUDIO,
            videoId = "video-$id",
            fileName = "file-$id",
            path = "",
        )

    private class FakeStore(
        val items: MutableMap<Int, DownloadItem> = mutableMapOf(),
    ) : DownloadEngineStore {
        private var nextId = 1
        val deleted = mutableListOf<Int>()

        override suspend fun insertDownloadItem(item: DownloadItem): Int {
            val id = nextId++
            items[id] = item.copy(id = id)
            return id
        }

        override suspend fun updateDownloadItem(item: DownloadItem) {
            items[item.id] = item
        }

        override suspend fun findDownloadItemById(id: Int): DownloadItem? = items[id]

        override suspend fun deleteDownloadItemById(id: Int) {
            deleted += id
            items.remove(id)
        }

        override suspend fun getAllDownloadItems(): List<DownloadItem> = items.values.toList()
    }

    private class FakeStreamSource : DownloadStreamSource {
        // Returning null short-circuits provider creation so tests never touch the network.
        override suspend fun loadStreams(videoId: String): Streams? = null

        override fun transportContext(videoId: String) = StreamTransportContext(videoId = videoId)
    }

    private class FakeListener : DownloadEngineListener {
        var idle = false
        var concurrentLimitReached = false
        val running = mutableListOf<Int>()
        val stopped = mutableListOf<Int>()

        override fun onRunning(item: DownloadItem) {
            running += item.id
        }

        override fun onProgress(item: DownloadItem, totalRead: Long) = Unit

        override fun onCompleted(item: DownloadItem) = Unit

        override fun onPaused(item: DownloadItem) = Unit

        override fun onFailed(item: DownloadItem) = Unit

        override fun onStopped(item: DownloadItem) {
            stopped += item.id
        }

        override fun onSelectionFailed(logMessage: String) = Unit

        override fun onDownloadError(cause: Throwable) = Unit

        override fun onDownloadFailedToast() = Unit

        override fun onConcurrentLimitReached() {
            concurrentLimitReached = true
        }

        override fun onIdle() {
            idle = true
        }
    }

    private fun newEngine(
        scope: kotlinx.coroutines.CoroutineScope,
        store: FakeStore,
        listener: FakeListener,
        maxConcurrentDownloads: Int,
    ) =
        DefaultDownloadEngine(
            scope = scope,
            store = store,
            streamSource = FakeStreamSource(),
            pathResolver = { _, fileName -> tempDir.resolve(fileName) },
            listener = listener,
            maxConcurrentDownloads = maxConcurrentDownloads,
        )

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
}
