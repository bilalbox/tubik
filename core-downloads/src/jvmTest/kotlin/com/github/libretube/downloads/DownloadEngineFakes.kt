package com.github.libretube.downloads

import com.github.libretube.api.obj.Streams
import com.github.libretube.db.obj.DownloadItem
import com.github.libretube.enums.FileType
import com.github.libretube.player.StreamTransportContext
import java.nio.file.Files
import kotlinx.coroutines.CompletableDeferred
import okio.BufferedSink

internal val tempDir = Files.createTempDirectory("download-engine-test")

internal fun item(id: Int = 0) =
    DownloadItem(
        id = id,
        type = FileType.AUDIO,
        videoId = "video-$id",
        fileName = "file-$id",
        path = "",
    )

internal class FakeStore(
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

internal fun fakeStreams() =
    Streams(
        title = "Test",
        description = "",
        uploader = "Uploader",
        uploaderUrl = null,
        thumbnailUrl = "",
        category = "",
        uploaderVerified = false,
        duration = 60L,
    )

internal fun itemWithFile(id: Int, downloadSize: Long = -1L): DownloadItem {
    val path = tempDir.resolve("file-$id-${System.nanoTime()}")
    Files.createFile(path)
    return DownloadItem(
        id = id,
        type = FileType.AUDIO,
        videoId = "video-$id",
        fileName = path.fileName.toString(),
        path = path.toString(),
        downloadSize = downloadSize,
    )
}

internal class FakeStreamSource(
    private val onLoad: suspend (String) -> Streams? = { null },
) : DownloadStreamSource {
    val loadCalls = mutableListOf<String>()
    val invalidated = mutableListOf<String>()

    override fun invalidate(videoId: String) {
        invalidated += videoId
    }

    override suspend fun loadStreams(videoId: String): Streams? {
        loadCalls += videoId
        return onLoad(videoId)
    }

    override fun transportContext(videoId: String) = StreamTransportContext(videoId = videoId)
}

internal class FakeListener : DownloadEngineListener {
    var idle = false
    val idleDeferred = CompletableDeferred<Unit>()
    val pausedDeferred = CompletableDeferred<Unit>()
    var concurrentLimitReached = false
    val running = mutableListOf<Int>()
    val progress = mutableListOf<Pair<Int, Long>>()
    val completed = mutableListOf<Int>()
    val paused = mutableListOf<Int>()
    val failed = mutableListOf<Int>()
    val stopped = mutableListOf<Int>()
    val errors = mutableListOf<Throwable>()

    override fun onRunning(item: DownloadItem) {
        running += item.id
    }

    override fun onProgress(item: DownloadItem, totalRead: Long) {
        progress += item.id to totalRead
    }

    override fun onCompleted(item: DownloadItem) {
        completed += item.id
    }

    override fun onPaused(item: DownloadItem) {
        paused += item.id
        pausedDeferred.complete(Unit)
    }

    override fun onFailed(item: DownloadItem) {
        failed += item.id
    }

    override fun onStopped(item: DownloadItem) {
        stopped += item.id
    }

    override fun onSelectionFailed(logMessage: String) = Unit

    override fun onDownloadError(cause: Throwable) {
        errors += cause
    }

    override fun onDownloadFailedToast() = Unit

    override fun onConcurrentLimitReached() {
        concurrentLimitReached = true
    }

    override fun onIdle() {
        idle = true
        idleDeferred.complete(Unit)
    }
}

internal fun newEngine(
    scope: kotlinx.coroutines.CoroutineScope,
    store: FakeStore,
    listener: FakeListener,
    maxConcurrentDownloads: Int,
    streamSource: DownloadStreamSource = FakeStreamSource(),
    providerFactory: (suspend (DownloadItem, Streams) -> DownloadProvider?)? = null,
) =
    DefaultDownloadEngine(
        scope = scope,
        store = store,
        streamSource = streamSource,
        pathResolver = { _, fileName -> tempDir.resolve(fileName) },
        listener = listener,
        maxConcurrentDownloads = maxConcurrentDownloads,
        providerFactory = providerFactory,
    )

internal fun chunkProvider(
    block: suspend (DownloadItem, BufferedSink) -> DownloadProgressResult,
): DownloadProvider =
    object : DownloadProvider {
        override suspend fun downloadNextChunk(
            item: DownloadItem,
            sink: BufferedSink,
        ): DownloadProgressResult = block(item, sink)
    }
