package com.github.libretube.downloads

import com.github.libretube.api.obj.Streams
import com.github.libretube.db.obj.DownloadItem
import com.github.libretube.enums.FileType
import com.github.libretube.obj.DownloadStatus
import com.github.libretube.player.StreamTransportContext
import java.nio.file.Path
import kotlinx.coroutines.flow.SharedFlow

/**
 * Portable download orchestrator: owns the queue, provider selection, and the chunked download
 * loop. Platform hosts supply persistence, stream loading, path resolution and side-effect hooks
 * (notifications, toasts, service lifecycle) via the collaborator interfaces below.
 */
interface DownloadEngine {
    /** Lifecycle events emitted for every tracked item, mirrored to the host UI. */
    val events: SharedFlow<Pair<Int, DownloadStatus>>

    /**
     * Assign a file path to [item], persist it and start (or enqueue) the download. Mirrors the
     * Android `start()` entry point: path is assigned before the DB insert.
     */
    fun startItem(item: DownloadItem)

    /** Resume (or enqueue, if the concurrent limit is reached) the item with [id]. */
    fun resume(id: Int)

    /** Pause the running/queued item with [id]. Paused items are never auto-resumed. */
    fun pause(id: Int)

    /** Stop and delete the item with [id], removing it from the queue and persistence. */
    fun stop(id: Int)

    /** Queue every unfinished item, then fill the free concurrent slots. */
    fun resumeAll()

    /** True while the item with [id] is actively downloading. */
    fun isDownloading(id: Int): Boolean

    /**
     * Reports [DownloadEngineListener.onIdle] if nothing is active or queued. For a host whose
     * request ended without starting an item.
     */
    fun stopIfIdle()

    /** Drop all in-memory queue state. Call on host teardown. */
    fun clear()
}

/** Thin persistence port over the download DAO methods the engine needs. */
interface DownloadEngineStore {
    suspend fun insertDownloadItem(item: DownloadItem): Int

    suspend fun updateDownloadItem(item: DownloadItem)

    suspend fun findDownloadItemById(id: Int): DownloadItem?

    suspend fun deleteDownloadItemById(id: Int)

    /**
     * All persisted download items, flattened across downloads (used by
     * [DownloadEngine.resumeAll]).
     */
    suspend fun getAllDownloadItems(): List<DownloadItem>
}

/** Supplies stream metadata and the per-video transport context used for provider selection. */
interface DownloadStreamSource {
    /** Load (and ideally cache) the streams for [videoId], or null on failure. */
    suspend fun loadStreams(videoId: String): Streams?

    /** Drops cached streams for [videoId], so the next [loadStreams] returns fresh URLs. */
    fun invalidate(videoId: String) = Unit

    /** Transport context (headers / user-agent / http client) for [videoId]. */
    fun transportContext(videoId: String): StreamTransportContext
}

/** Resolves the on-disk destination path for a download item. */
fun interface DownloadPathResolver {
    fun path(type: FileType, fileName: String): Path
}

/**
 * Host callbacks for platform side effects. All methods are invoked from the engine's coroutine
 * scope; implementations must be quick and non-blocking (e.g. post a notification, show a toast,
 * stop a service).
 */
interface DownloadEngineListener {
    /** An item started running; set up its progress notification. */
    fun onRunning(item: DownloadItem)

    /** Progress update with the total bytes written so far. */
    fun onProgress(item: DownloadItem, totalRead: Long)

    /** An item finished downloading. */
    fun onCompleted(item: DownloadItem)

    /** An item was paused. */
    fun onPaused(item: DownloadItem)

    /** An item failed after exhausting retries. */
    fun onFailed(item: DownloadItem)

    /** An item was stopped/removed; cancel its notification. */
    fun onStopped(item: DownloadItem)

    /** Stream/format selection failed; [logMessage] carries the technical detail for logging. */
    fun onSelectionFailed(logMessage: String)

    /** A chunk download raised a transient exception, surfaced to the user. */
    fun onDownloadError(cause: Throwable)

    /** Retries were exhausted; show the hard-failure toast. */
    fun onDownloadFailedToast()

    /** A resume was rejected because the concurrent limit is reached. */
    fun onConcurrentLimitReached()

    /** No active or queued downloads remain; the host may stop the service. */
    fun onIdle()
}
