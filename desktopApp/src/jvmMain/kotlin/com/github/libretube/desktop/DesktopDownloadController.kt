package com.github.libretube.desktop

import com.github.libretube.db.dao.DownloadDao
import com.github.libretube.db.obj.DownloadWithItems
import com.github.libretube.domain.DomainRuntime
import com.github.libretube.downloads.DownloadEngine
import com.github.libretube.downloads.nioPath
import com.github.libretube.obj.DownloadStatus
import com.github.libretube.shared.ui.downloads.DownloadController
import com.github.libretube.shared.ui.downloads.DownloadEvent
import kotlin.io.path.Path
import kotlin.io.path.deleteIfExists
import kotlin.io.path.exists
import kotlin.io.path.fileSize
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Desktop [DownloadController] over the process-scoped [DownloadEngine] and Room DAO. Collects
 * engine events only while the Downloads page is shown ([start]/[stop]).
 */
class DesktopDownloadController(
    private val engine: DownloadEngine,
    private val scope: CoroutineScope,
    private val io: CoroutineDispatcher = Dispatchers.IO,
    private val dao: () -> DownloadDao = { DomainRuntime.database().downloadDao() },
) : DownloadController {
    override val events = MutableSharedFlow<DownloadEvent>(extraBufferCapacity = BUFFER)

    private val running = mutableSetOf<Int>()
    private var job: Job? = null

    fun start() {
        if (job != null) return
        job = scope.launch {
            engine.events.collect { (id, status) -> onStatus(id, status) }
        }
    }

    fun stop() {
        job?.cancel()
        job = null
        running.forEach { events.tryEmit(DownloadEvent(it, isRunning = false)) }
        running.clear()
    }

    private fun onStatus(id: Int, status: DownloadStatus) {
        val isRunning = status is DownloadStatus.Progress
        if (isRunning) running += id else running -= id
        events.tryEmit(DownloadEvent(id, isRunning))
    }

    override fun toggle(itemIds: List<Int>) {
        if (itemIds.any(engine::isDownloading)) {
            itemIds.forEach(engine::pause)
        } else {
            itemIds.forEach(engine::resume)
        }
    }

    override fun resumeAll() = engine.resumeAll()

    override fun bytes(entry: DownloadWithItems): Map<Int, Long> =
        entry.downloadItems.associate { item ->
            val file = item.nioPath
            item.id to runCatching { if (file.exists()) file.fileSize() else 0L }.getOrDefault(0L)
        }

    override suspend fun delete(entry: DownloadWithItems) {
        entry.downloadItems.forEach {
            if (engine.isDownloading(it.id)) engine.pause(it.id)
            val _ = runCatching { it.nioPath.deleteIfExists() }
        }
        entry.download.thumbnailPath?.let { path ->
            val _ = runCatching { Path(path).deleteIfExists() }
        }
        withContext(io) { dao().deleteDownload(entry.download) }
    }

    private companion object {
        const val BUFFER = 64
    }
}

/** Convenience factory over [DesktopDownloadHost]. */
fun DesktopDownloadController(
    host: DesktopDownloadHost,
    scope: CoroutineScope,
): DesktopDownloadController = DesktopDownloadController(host.engine, scope)
