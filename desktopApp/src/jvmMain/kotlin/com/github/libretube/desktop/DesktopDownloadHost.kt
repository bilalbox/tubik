package com.github.libretube.desktop

import com.github.libretube.api.MediaServiceRepository
import com.github.libretube.api.obj.Streams
import com.github.libretube.db.obj.DownloadItem
import com.github.libretube.domain.DomainRuntime
import com.github.libretube.downloads.DefaultDownloadEngine
import com.github.libretube.downloads.DownloadEngine
import com.github.libretube.downloads.DownloadEngineListener
import com.github.libretube.downloads.DownloadEngineStore
import com.github.libretube.downloads.DownloadStreamSource
import com.github.libretube.player.StreamTransportContext
import java.nio.file.Path
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executors
import kotlin.coroutines.cancellation.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.cancel
import kotlinx.coroutines.withContext

/**
 * Process-scoped host for [DefaultDownloadEngine]: one coroutine scope for the life of the desktop
 * app (not a service). Side effects are notices only — tray notifications live in [DesktopTray].
 *
 * [downloadRoot] is read when each **new** item starts so a Settings path change does not recreate
 * the engine; in-flight and completed downloads keep their stored absolute paths.
 */
class DesktopDownloadHost(
    downloadRoot: () -> Path,
    io: CoroutineDispatcher = Dispatchers.IO,
    onNotice: (String) -> Unit = {},
) {
    constructor(
        downloadRoot: Path,
        io: CoroutineDispatcher = Dispatchers.IO,
        onNotice: (String) -> Unit = {},
    ) : this({ downloadRoot }, io, onNotice)

    private val dispatcher = Executors.newSingleThreadExecutor().asCoroutineDispatcher()
    private val scope = CoroutineScope(SupervisorJob() + dispatcher)
    private val streamSource = CachingStreamSource(onNotice, io)

    val engine: DownloadEngine =
        DefaultDownloadEngine(
            scope = scope,
            store = DaoStore(io),
            streamSource = streamSource,
            pathResolver = DesktopDownloadRoots.pathResolver(downloadRoot),
            listener = NoticeListener(onNotice),
        )

    fun dispose() {
        scope.cancel()
        dispatcher.close()
        engine.clear()
        streamSource.clear()
    }

    private class DaoStore(private val io: CoroutineDispatcher) : DownloadEngineStore {
        private val dao
            get() = DomainRuntime.database().downloadDao()

        override suspend fun insertDownloadItem(item: DownloadItem): Int =
            dao.insertDownloadItem(item).toInt()

        override suspend fun updateDownloadItem(item: DownloadItem) = dao.updateDownloadItem(item)

        override suspend fun findDownloadItemById(id: Int): DownloadItem? =
            dao.findDownloadItemById(id)

        override suspend fun deleteDownloadItemById(id: Int) = dao.deleteDownloadItemById(id)

        override suspend fun getAllDownloadItems(): List<DownloadItem> =
            withContext(io) { dao.getAll().flatMap { it.downloadItems } }
    }

    private class CachingStreamSource(
        private val onNotice: (String) -> Unit,
        private val io: CoroutineDispatcher,
    ) : DownloadStreamSource {
        private val cached = ConcurrentHashMap<String, Streams>()

        @Suppress("TooGenericExceptionCaught") // Extractor failures are user-facing notices.
        override suspend fun loadStreams(videoId: String): Streams? {
            cached[videoId]?.let {
                return it
            }
            return try {
                withContext(io) { MediaServiceRepository.instance.getStreams(videoId) }
                    .also { cached[videoId] = it }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                onNotice(e.localizedMessage ?: "Could not load streams")
                null
            }
        }

        override fun invalidate(videoId: String) {
            cached.remove(videoId)
            MediaServiceRepository.instance.invalidateStreamsCache(videoId)
        }

        override fun transportContext(videoId: String): StreamTransportContext =
            MediaServiceRepository.instance.getStreamTransportContext(videoId)

        fun clear() = cached.clear()
    }

    private class NoticeListener(private val onNotice: (String) -> Unit) : DownloadEngineListener {
        override fun onRunning(item: DownloadItem) = Unit

        override fun onProgress(item: DownloadItem, totalRead: Long) = Unit

        override fun onCompleted(item: DownloadItem) = Unit

        override fun onPaused(item: DownloadItem) = Unit

        override fun onFailed(item: DownloadItem) = Unit

        override fun onStopped(item: DownloadItem) = Unit

        override fun onSelectionFailed(logMessage: String) = onNotice("Download failed")

        override fun onDownloadError(cause: Throwable) =
            onNotice("Download: ${cause.message ?: "failed"}")

        override fun onDownloadFailedToast() = onNotice("Download failed")

        override fun onConcurrentLimitReached() = onNotice("Concurrent downloads limit reached")

        /** Process-scoped: stay alive even when the queue is empty. */
        override fun onIdle() = Unit
    }
}
