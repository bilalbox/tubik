package com.github.libretube.downloads

import com.github.libretube.api.obj.PipedStream
import com.github.libretube.api.obj.Streams
import com.github.libretube.db.obj.DownloadItem
import com.github.libretube.enums.FileType
import com.github.libretube.obj.DownloadStatus
import java.nio.file.StandardOpenOption
import kotlin.coroutines.cancellation.CancellationException
import kotlin.io.path.createFile
import kotlin.io.path.deleteIfExists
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
import okhttp3.HttpUrl.Companion.toHttpUrl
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
    private val _events = MutableSharedFlow<Pair<Int, DownloadStatus>>()
    override val events: SharedFlow<Pair<Int, DownloadStatus>> = _events

    override fun startItem(item: DownloadItem) {
        item.path =
            pathResolver
                .path(item.type, item.fileName)
                .apply { deleteIfExists() }
                .createFile()
                .toString()

        scope.launch {
            item.id = store.insertDownloadItem(item)

            if (tryClaimSlot(item.id)) {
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
                val created = streams?.let {
                    if (providerFactory != null) {
                        providerFactory.invoke(item, it)
                    } else {
                        createDownloadProvider(item, it)
                    }
                }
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

    private suspend fun createDownloadProvider(
        item: DownloadItem,
        streams: Streams,
    ): DownloadProvider? {
        val transportContext = streamSource.transportContext(item.videoId)
        val persistItem: suspend (DownloadItem) -> Unit = { store.updateDownloadItem(it) }
        return if (item.type == FileType.SUBTITLE) {
            // subtitles are always plain files and don't use SABR
            val subtitleUrl = streams.subtitles.firstOrNull { it.code == item.language }?.url
            if (subtitleUrl == null) {
                emitSelectionFailure(
                    item.id,
                    logMessage = "No matching subtitle found for language ${item.language}",
                    message = "No matching subtitle found",
                )
                null
            } else {
                RawByteStreamDownloadProvider(
                    subtitleUrl.toHttpUrl(),
                    transportContext,
                    persistItem = persistItem,
                )
            }
        } else {
            val selectedStream = selectMatchingStream(streams, item)
            val streamUrl = selectedStream?.url
            when {
                selectedStream == null -> {
                    emitSelectionFailure(
                        item.id,
                        logMessage =
                            "No matching stream found for ${item.fileName} " +
                                "format=${item.format} quality=${item.quality}",
                        message = "No matching stream found",
                    )
                    null
                }
                streamUrl?.startsWith("http") == true ->
                    RawByteStreamDownloadProvider(
                        streamUrl.toHttpUrl(),
                        transportContext,
                        persistItem = persistItem,
                    )
                else ->
                    SabrDownloadProvider(
                        item,
                        streams,
                        selectedStream,
                        transportContext,
                        persistProgress = persistItem,
                    )
            }
        }
    }

    private suspend fun emitSelectionFailure(id: Int, logMessage: String, message: String) {
        listener.onSelectionFailed(logMessage)
        _events.emit(id to DownloadStatus.Error(message, null))
    }

    private class DownloadLoopState(var totalRead: Long, var retries: Int = 0)

    /**
     * Starts and progresses until the download is canceled or finished.
     *
     * You should probably not call this directly, call [selectFormatAndDownloadFile].
     */
    @Suppress("InjectDispatcher") // Flush/close stay on IO; the caller owns the download scope.
    private suspend fun downloadFile(item: DownloadItem, downloadProvider: DownloadProvider) {
        listener.onRunning(item)

        val sink = item.nioPath.sink(StandardOpenOption.APPEND).buffer()
        val loopState = DownloadLoopState(totalRead = item.nioPath.fileSize())
        try {
            while (downloadQueue.isRunning(item.id) && !item.isFinished) {
                val shouldContinue = stepDownloadChunk(item, downloadProvider, sink, loopState)
                if (!shouldContinue) break
            }
        } catch (e: CancellationException) {
            handleCancellation(item.id)
            throw e
        } finally {
            withContext(NonCancellable + Dispatchers.IO) {
                val _ = runCatching { sink.flush() }
                runCatching { sink.close() }
            }
        }

        finalizeDownloadLoop(item)
        startNextEnqueueDownload()
        stopServiceIfDone()
    }

    @Suppress(
        "TooGenericExceptionCaught",
    ) // Any chunk failure marks the item failed and is surfaced.
    private suspend fun stepDownloadChunk(
        item: DownloadItem,
        downloadProvider: DownloadProvider,
        sink: BufferedSink,
        loopState: DownloadLoopState,
    ): Boolean {
        return try {
            when (val result = downloadProvider.downloadNextChunk(item, sink)) {
                DownloadProgressResult.DownloadComplete -> {
                    listener.onCompleted(item)
                    _events.emit(item.id to DownloadStatus.Completed)
                    downloadQueue.remove(item.id)
                    false
                }
                DownloadProgressResult.Failed -> handleChunkFailure(item, loopState)
                is DownloadProgressResult.Progressed -> {
                    loopState.retries = 0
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
            downloadQueue.markFailed(item.id)
            listener.onDownloadError(e)
            _events.emit(item.id to DownloadStatus.Error(e.message.toString(), e))
            false
        }
    }

    private suspend fun handleChunkFailure(
        item: DownloadItem,
        loopState: DownloadLoopState,
    ): Boolean {
        if (loopState.retries < MAX_SEGMENT_RETRIES) {
            delay(RETRY_DELAY_MS)
            loopState.retries++
            return true
        }
        listener.onFailed(item)
        downloadQueue.markFailed(item.id)
        listener.onDownloadFailedToast()
        _events.emit(item.id to DownloadStatus.Error(downloadFailedMessage, null))
        return false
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
            if (
                dbItem != null &&
                    (dbItem.downloadSize <= 0L || dbItem.nioPath.fileSize() < dbItem.downloadSize)
            ) {
                resume(id)
                return
            } else {
                downloadQueue.remove(id)
            }
        }
    }

    private fun selectMatchingStream(streams: Streams, item: DownloadItem): PipedStream? {
        val streamList =
            when (item.type) {
                FileType.AUDIO -> streams.audioStreams
                FileType.VIDEO -> streams.videoStreams
                FileType.SUBTITLE -> null
            } ?: return null

        return streamList.find {
            it.format == item.format &&
                it.quality == item.quality &&
                (item.language.isNullOrEmpty() || it.audioTrackLocale == item.language)
        }
            ?: streamList.find { it.format == item.format && it.quality == item.quality }
            ?: streamList.find { it.quality == item.quality }
            ?: streamList.firstOrNull()
    }

    /** Stop service if no downloads are active. */
    private fun stopServiceIfDone() {
        if (downloadQueue.activeCount() == 0 && downloadQueue.nextQueuedId() == null) {
            listener.onIdle()
        }
    }

    companion object {
        private const val MAX_SEGMENT_RETRIES = 3
        private const val RETRY_DELAY_MS = 200L
    }
}
