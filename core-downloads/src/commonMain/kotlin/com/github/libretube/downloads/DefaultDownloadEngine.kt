package com.github.libretube.downloads

import com.github.libretube.api.obj.Streams
import com.github.libretube.db.obj.DownloadItem
import com.github.libretube.obj.DownloadStatus
import java.io.IOException
import java.nio.file.StandardOpenOption
import java.util.concurrent.atomic.AtomicInteger
import kotlin.coroutines.cancellation.CancellationException
import kotlin.io.path.createFile
import kotlin.io.path.deleteIfExists
import kotlin.io.path.exists
import kotlin.io.path.fileSize
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okio.BufferedSink
import okio.buffer
import okio.sink

/**
 * Default [DownloadEngine] extracted from the Android `DownloadService`. Behaviour is preserved
 * verbatim; only the Android side effects (notifications, toasts, service lifecycle) are delegated
 * to [listener], and persistence / stream loading / path resolution are injected.
 */
@Suppress("TooManyFunctions") // Faithful port of the Android DownloadService download loop.
class DefaultDownloadEngine(
    private val scope: CoroutineScope,
    private val store: DownloadEngineStore,
    private val streamSource: DownloadStreamSource,
    private val pathResolver: DownloadPathResolver,
    private val listener: DownloadEngineListener,
    private val downloadFailedMessage: String = "Download failed",
    private val maxConcurrentDownloads: Int = DownloadLimits.MAX_CONCURRENT_DOWNLOADS,
    private val providerFactory: (suspend (DownloadItem, Streams) -> DownloadProvider?)? = null,
) : DownloadEngine {
    private val downloadQueue = DownloadQueueTracker()

    private val streamProviders =
        StreamDownloadProviders(store, streamSource, ::emitSelectionFailure)

    /** Items handed to [startItem] that are not in [downloadQueue] yet. */
    private val startingItems = AtomicInteger()
    private val _events = MutableSharedFlow<Pair<Int, DownloadStatus>>()
    override val events: SharedFlow<Pair<Int, DownloadStatus>> = _events

    override fun startItem(item: DownloadItem) {
        try {
            item.path =
                pathResolver
                    .path(item.type, item.fileName)
                    .apply { deleteIfExists() }
                    .createFile()
                    .toString()
        } catch (e: IOException) {
            // No space, or the storage is gone.
            listener.onDownloadError(e)
            stopServiceIfDone()
            return
        }

        startingItems.incrementAndGet()
        scope.launch {
            val claimed =
                try {
                    item.id = store.insertDownloadItem(item)
                    tryClaimSlot(item.id)
                } finally {
                    startingItems.decrementAndGet()
                }

            if (claimed) {
                selectFormatAndDownloadFile(item)
            } else {
                downloadQueue.enqueue(item.id)
                _events.emit(item.id to DownloadStatus.Paused)
                stopServiceIfDone()
            }
        }
    }

    override fun resume(id: Int) {
        val claimed =
            synchronized(downloadQueue) {
                // If file is already downloading then avoid new download job.
                if (downloadQueue.isRunning(id)) return
                if (!mayStartNewDownload()) {
                    downloadQueue.enqueue(id)
                    false
                } else {
                    downloadQueue.markRunning(id)
                    true
                }
            }
        if (!claimed) {
            listener.onConcurrentLimitReached()
            scope.launch { _events.emit(id to DownloadStatus.Paused) }
            return
        }

        scope.launch {
            val file =
                try {
                    store.findDownloadItemById(id)
                } catch (e: CancellationException) {
                    handleCancellation(id)
                    throw e
                }
            if (file == null) {
                downloadQueue.remove(id)
                startNextEnqueueDownload()
                stopServiceIfDone()
                return@launch
            }
            selectFormatAndDownloadFile(file)
        }
    }

    override fun pause(id: Int) {
        downloadQueue.markPaused(id)
        scope.launch { _events.emit(id to DownloadStatus.Paused) }
        stopServiceIfDone()
    }

    override fun stop(id: Int) {
        scope.launch {
            downloadQueue.remove(id)
            _events.emit(id to DownloadStatus.Stopped)

            val item = store.findDownloadItemById(id)
            if (item != null) {
                listener.onStopped(item)
                store.deleteDownloadItemById(id)
            }
            stopServiceIfDone()
        }
    }

    override fun resumeAll() {
        scope.launch {
            val incompleteItems = store.getAllDownloadItems().filter { !it.isFinished }

            val candidates =
                synchronized(downloadQueue) {
                    incompleteItems.forEach {
                        if (!downloadQueue.isRunning(it.id)) {
                            downloadQueue.enqueue(it.id)
                        }
                    }

                    val slotsToFill = maxConcurrentDownloads - downloadQueue.activeCount()
                    if (slotsToFill > 0) {
                        incompleteItems
                            .filter {
                                downloadQueue.stateOf(it.id) == DownloadQueueTracker.State.QUEUED
                            }
                            .take(slotsToFill)
                            .onEach { downloadQueue.markRunning(it.id) }
                    } else {
                        emptyList()
                    }
                }

            candidates.forEach { item -> launch { selectFormatAndDownloadFile(item) } }

            stopServiceIfDone()
        }
    }

    override fun isDownloading(id: Int): Boolean = downloadQueue.isRunning(id)

    override fun stopIfIdle() = stopServiceIfDone()

    override fun clear() = downloadQueue.clear()

    /**
     * Returns true if the current amount of downloads is still less than the maximum amount of
     * concurrent downloads.
     */
    private fun mayStartNewDownload(): Boolean =
        downloadQueue.activeCount() < maxConcurrentDownloads

    private fun tryClaimSlot(id: Int): Boolean =
        synchronized(downloadQueue) {
            if (downloadQueue.isRunning(id) || !mayStartNewDownload()) {
                false
            } else {
                downloadQueue.markRunning(id)
                true
            }
        }

    /** Download file and emit [DownloadStatus] to the collectors of [events] and the host. */
    private suspend fun selectFormatAndDownloadFile(item: DownloadItem) {
        val provider = resolveProviderOrNull(item) ?: return
        if (!downloadQueue.isRunning(item.id)) {
            releaseInactiveSlot(item)
            return
        }
        downloadFile(item, provider)
    }

    @Suppress(
        "TooGenericExceptionCaught",
    ) // Any stream-loading failure marks the item failed and releases its slot.
    private suspend fun resolveProviderOrNull(item: DownloadItem): DownloadProvider? {
        return try {
            val streams = streamSource.loadStreams(item.videoId)
            if (!downloadQueue.isRunning(item.id)) {
                releaseInactiveSlot(item)
                null
            } else {
                val created = streams?.let { createProvider(item, it) }
                if (created == null) {
                    downloadQueue.markFailed(item.id)
                    startNextEnqueueDownload()
                    stopServiceIfDone()
                }
                created
            }
        } catch (e: CancellationException) {
            handleCancellation(item.id)
            throw e
        } catch (e: Exception) {
            if (downloadQueue.isRunning(item.id)) {
                downloadQueue.markFailed(item.id)
            }
            listener.onDownloadError(e)
            _events.emit(item.id to DownloadStatus.Error(e.message.toString(), e))
            startNextEnqueueDownload()
            stopServiceIfDone()
            null
        }
    }

    private suspend fun createProvider(item: DownloadItem, streams: Streams): DownloadProvider? =
        if (providerFactory != null) {
            providerFactory.invoke(item, streams)
        } else {
            streamProviders.create(item, streams)
        }

    private suspend fun releaseInactiveSlot(item: DownloadItem) {
        if (downloadQueue.stateOf(item.id) == DownloadQueueTracker.State.PAUSED) {
            listener.onPaused(item)
        }
        startNextEnqueueDownload()
        stopServiceIfDone()
    }

    private suspend fun handleCancellation(id: Int) {
        withContext(NonCancellable) {
            if (downloadQueue.isRunning(id)) {
                downloadQueue.remove(id)
            }
            if (scope.isActive) {
                startNextEnqueueDownload()
            }
            stopServiceIfDone()
        }
    }

    private suspend fun emitSelectionFailure(id: Int, logMessage: String, message: String) {
        listener.onSelectionFailed(logMessage)
        _events.emit(id to DownloadStatus.Error(message, null))
    }

    private class DownloadLoopState(
        val sink: BufferedSink,
        var provider: DownloadProvider,
        var totalRead: Long,
        var retries: Int = 0,
        /** How often the stream URLs were renewed since the last progress. */
        var renewals: Int = 0,
    )

    /**
     * Starts and progresses until the download is canceled or finished.
     *
     * You should probably not call this directly, call [selectFormatAndDownloadFile].
     */
    @Suppress("InjectDispatcher") // Flush/close stay on IO; the caller owns the download scope.
    private suspend fun downloadFile(item: DownloadItem, downloadProvider: DownloadProvider) {
        listener.onRunning(item)

        val loopState =
            try {
                openPartialFile(item, downloadProvider)
            } catch (e: IOException) {
                failItem(item, e)
                startNextEnqueueDownload()
                stopServiceIfDone()
                return
            }
        val sink = loopState.sink
        try {
            while (downloadQueue.isRunning(item.id) && !item.isFinished) {
                if (!stepDownloadChunk(item, loopState)) break
            }
        } catch (e: CancellationException) {
            handleCancellation(item.id)
            throw e
        } finally {
            withContext(NonCancellable + Dispatchers.IO) {
                runCatching { sink.flush() }
                runCatching { sink.close() }
            }
        }

        finalizeDownloadLoop(item)
        startNextEnqueueDownload()
        stopServiceIfDone()
    }

    /** Opens the item's file to continue it, starting over if the partial file is gone. */
    private suspend fun openPartialFile(
        item: DownloadItem,
        provider: DownloadProvider,
    ): DownloadLoopState {
        val path = item.nioPath
        if (!path.exists()) {
            item.currentDownloadPositionMillis = null
            item.sabrNextSegmentNumber = null
            store.updateDownloadItem(item)
        }
        val sink = path.sink(StandardOpenOption.CREATE, StandardOpenOption.APPEND).buffer()
        return DownloadLoopState(sink, provider, totalRead = path.fileSize())
    }

    private suspend fun failItem(item: DownloadItem, cause: Exception) {
        downloadQueue.markFailed(item.id)
        // The cause may be the cached streams, so a later resume loads them again.
        streamSource.invalidate(item.videoId)
        listener.onFailed(item)
        listener.onDownloadError(cause)
        _events.emit(item.id to DownloadStatus.Error(cause.message.toString(), cause))
    }

    @Suppress(
        "TooGenericExceptionCaught",
    ) // Any chunk failure marks the item failed and is surfaced.
    private suspend fun stepDownloadChunk(
        item: DownloadItem,
        loopState: DownloadLoopState,
    ): Boolean {
        return try {
            when (val result = loopState.provider.downloadNextChunk(item, loopState.sink)) {
                DownloadProgressResult.DownloadComplete -> {
                    listener.onCompleted(item)
                    _events.emit(item.id to DownloadStatus.Completed)
                    downloadQueue.remove(item.id)
                    false
                }
                DownloadProgressResult.Failed -> handleChunkFailure(item, loopState)
                is DownloadProgressResult.Progressed -> {
                    loopState.retries = 0
                    loopState.renewals = 0
                    loopState.totalRead += result.bytes
                    _events.emit(
                        item.id to
                            DownloadStatus.Progress(
                                result.bytes,
                                loopState.totalRead,
                                item.downloadSize,
                            ),
                    )
                    listener.onProgress(item, loopState.totalRead)
                    true
                }
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            failItem(item, e)
            false
        }
    }

    private suspend fun handleChunkFailure(
        item: DownloadItem,
        loopState: DownloadLoopState,
    ): Boolean {
        val retries = loopState.retries < MAX_SEGMENT_RETRIES
        if (retries) {
            delay(RETRY_DELAY_MS)
            loopState.retries++
        }
        val mayRenew = loopState.renewals < MAX_RENEWALS
        if (retries || (mayRenew && renewProvider(item, loopState))) return true

        // Loading fresh streams takes a while, in which the item may have been paused or removed.
        if (downloadQueue.isRunning(item.id)) {
            streamSource.invalidate(item.videoId)
            listener.onFailed(item)
            downloadQueue.markFailed(item.id)
            listener.onDownloadFailedToast()
            _events.emit(item.id to DownloadStatus.Error(downloadFailedMessage, null))
        }
        return false
    }

    /**
     * Stream URLs expire after some hours, so a download that was paused or is slow outlives them.
     * YouTube also limits about a quarter of them to the first minute, fresh ones included. Loads
     * others and continues where the file ends.
     */
    private suspend fun renewProvider(item: DownloadItem, loopState: DownloadLoopState): Boolean {
        loopState.renewals++
        loopState.sink.flush()
        streamSource.invalidate(item.videoId)
        val fresh = streamSource.loadStreams(item.videoId)?.let { createProvider(item, it) }
        if (fresh != null) {
            loopState.provider = fresh
            loopState.retries = 0
        }
        return fresh != null
    }

    private suspend fun finalizeDownloadLoop(item: DownloadItem) {
        if (downloadQueue.isRunning(item.id) && item.isFinished) {
            listener.onCompleted(item)
            _events.emit(item.id to DownloadStatus.Completed)
            downloadQueue.remove(item.id)
        } else if (downloadQueue.stateOf(item.id) == DownloadQueueTracker.State.PAUSED) {
            listener.onPaused(item)
            _events.emit(item.id to DownloadStatus.Paused)
        }
    }

    private suspend fun startNextEnqueueDownload() {
        while (mayStartNewDownload()) {
            val id = downloadQueue.nextQueuedId() ?: return
            val dbItem = store.findDownloadItemById(id)
            if (dbItem != null && !dbItem.isFinished) {
                resume(id)
                return
            } else {
                downloadQueue.remove(id)
            }
        }
    }

    /** Stop service if no downloads are active. */
    private fun stopServiceIfDone() {
        val isIdle =
            startingItems.get() == 0 &&
                downloadQueue.activeCount() == 0 &&
                downloadQueue.nextQueuedId() == null
        if (isIdle) {
            listener.onIdle()
        }
    }

    companion object {
        private const val MAX_SEGMENT_RETRIES = 3
        private const val MAX_RENEWALS = 3
        private const val RETRY_DELAY_MS = 200L
    }
}
