package com.github.libretube.services

import android.app.NotificationManager
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Binder
import android.os.Build
import android.os.IBinder
import android.util.Log
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationCompat.Builder
import androidx.core.app.ServiceCompat
import androidx.core.content.getSystemService
import androidx.lifecycle.LifecycleService
import com.github.libretube.LibreTubeApp.Companion.DOWNLOAD_CHANNEL_NAME
import com.github.libretube.R
import com.github.libretube.api.MediaServiceRepository
import com.github.libretube.api.obj.Streams
import com.github.libretube.api.obj.toDownloadSegment
import com.github.libretube.constants.IntentData
import com.github.libretube.db.DatabaseHolder.Database
import com.github.libretube.db.obj.Download
import com.github.libretube.db.obj.DownloadChapter
import com.github.libretube.db.obj.DownloadItem
import com.github.libretube.domain.SponsorBlock
import com.github.libretube.downloads.DefaultDownloadEngine
import com.github.libretube.downloads.DownloadEngine
import com.github.libretube.downloads.DownloadEngineListener
import com.github.libretube.downloads.DownloadEngineStore
import com.github.libretube.downloads.DownloadPathResolver
import com.github.libretube.downloads.DownloadStreamSource
import com.github.libretube.enums.FileType
import com.github.libretube.enums.NotificationId
import com.github.libretube.extensions.TAG
import com.github.libretube.extensions.parcelableExtra
import com.github.libretube.extensions.toLocalDate
import com.github.libretube.extensions.toastFromMainDispatcher
import com.github.libretube.extensions.toastFromMainThread
import com.github.libretube.helpers.DownloadHelper
import com.github.libretube.helpers.ImageHelper
import com.github.libretube.obj.DownloadStatus
import com.github.libretube.parcelable.DownloadData
import com.github.libretube.parcelable.toDownloadItems
import com.github.libretube.player.StreamTransportContext
import com.github.libretube.receivers.NotificationReceiver.Companion.ACTION_DOWNLOAD_PAUSE
import com.github.libretube.receivers.NotificationReceiver.Companion.ACTION_DOWNLOAD_RESUME
import com.github.libretube.receivers.NotificationReceiver.Companion.ACTION_DOWNLOAD_STOP
import java.net.HttpURLConnection
import java.nio.file.Path
import java.util.concurrent.Executors
import kotlin.io.path.div
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.cancel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Download service with custom implementation of downloading using [HttpURLConnection].
 *
 * Hosts the portable [DownloadEngine]: the service owns notifications, foreground-service
 * lifecycle, the binder and intents, while the engine owns the queue and download loop.
 */
class DownloadService : LifecycleService() {
    private val binder = LocalBinder()
    private val dispatcher = Executors.newSingleThreadExecutor().asCoroutineDispatcher()
    private val serviceScope = CoroutineScope(SupervisorJob() + dispatcher)

    private lateinit var notificationManager: NotificationManager
    private lateinit var summaryNotificationBuilder: Builder
    private lateinit var notifications: DownloadNotificationManager
    private lateinit var engine: DownloadEngine

    private val streamSource = CachingStreamSource()

    val downloadFlow: SharedFlow<Pair<Int, DownloadStatus>>
        get() = engine.events

    override fun onCreate() {
        super.onCreate()
        IS_DOWNLOAD_RUNNING = true
        notificationManager = getSystemService()!!
        notifications = DownloadNotificationManager(this, notificationManager)
        engine = createEngine()
        notifyForeground()
        sendBroadcast(Intent(ACTION_SERVICE_STARTED))
    }

    private fun createEngine(): DownloadEngine {
        val store =
            object : DownloadEngineStore {
                override suspend fun insertDownloadItem(item: DownloadItem): Int =
                    Database.downloadDao().insertDownloadItem(item).toInt()

                override suspend fun updateDownloadItem(item: DownloadItem) =
                    Database.downloadDao().updateDownloadItem(item)

                override suspend fun findDownloadItemById(id: Int): DownloadItem? =
                    Database.downloadDao().findDownloadItemById(id)

                override suspend fun deleteDownloadItemById(id: Int) =
                    Database.downloadDao().deleteDownloadItemById(id)

                override suspend fun getAllDownloadItems(): List<DownloadItem> =
                    withContext(Dispatchers.IO) {
                        Database.downloadDao().getAll().flatMap { it.downloadItems }
                    }
            }

        val pathResolver = DownloadPathResolver { type, fileName ->
            val directory =
                when (type) {
                    FileType.AUDIO -> DownloadHelper.AUDIO_DIR
                    FileType.VIDEO -> DownloadHelper.VIDEO_DIR
                    FileType.SUBTITLE -> DownloadHelper.SUBTITLE_DIR
                }
            getDownloadPath(directory, fileName)
        }

        return DefaultDownloadEngine(
            scope = serviceScope,
            store = store,
            streamSource = streamSource,
            pathResolver = pathResolver,
            listener = createListener(),
            downloadFailedMessage = getString(R.string.download_failed),
        )
    }

    /** Android side effects (notifications, toasts, service lifecycle) for the engine. */
    private fun createListener(): DownloadEngineListener =
        object : DownloadEngineListener {
            override fun onRunning(item: DownloadItem) = notifications.onRunning(item)

            override fun onProgress(item: DownloadItem, totalRead: Long) =
                notifications.onProgress(item, totalRead)

            override fun onCompleted(item: DownloadItem) = notifications.onCompleted(item)

            override fun onPaused(item: DownloadItem) = notifications.onPaused(item)

            override fun onFailed(item: DownloadItem) = notifications.onFailed(item)

            override fun onStopped(item: DownloadItem) = notifications.onStopped(item)

            override fun onSelectionFailed(logMessage: String) {
                Log.e(TAG(), logMessage)
                toastFromMainThread(getString(R.string.download_failed))
            }

            override fun onDownloadError(cause: Throwable) {
                toastFromMainThread("${getString(R.string.download)}: ${cause.message}")
                Log.e(this@DownloadService::class.java.name, cause.stackTraceToString())
            }

            override fun onDownloadFailedToast() {
                toastFromMainThread(
                    "${getString(R.string.download)}: ${getString(R.string.download_failed)}",
                )
            }

            override fun onConcurrentLimitReached() {
                toastFromMainThread(getString(R.string.concurrent_downloads_limit_reached))
            }

            /** Stop service if no downloads are active. */
            override fun onIdle() {
                ServiceCompat.stopForeground(
                    this@DownloadService,
                    ServiceCompat.STOP_FOREGROUND_DETACH,
                )
                sendBroadcast(Intent(ACTION_SERVICE_STOPPED))
                stopSelf()
            }
        }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        super.onStartCommand(intent, flags, startId)
        val downloadId = intent?.getIntExtra("id", -1)
        when (intent?.action) {
            ACTION_DOWNLOAD_RESUME -> engine.resume(downloadId!!)
            ACTION_DOWNLOAD_PAUSE -> engine.pause(downloadId!!)
            ACTION_DOWNLOAD_STOP -> engine.stop(downloadId!!)
            ACTION_RESUME_ALL -> engine.resumeAll()
        }
        val downloadData =
            intent?.parcelableExtra<DownloadData>(IntentData.downloadData)
                ?: return START_NOT_STICKY
        val videoId = downloadData.videoId
        serviceScope.launch {
            val streams = streamSource.loadStreams(videoId) ?: return@launch
            storeVideoMetadata(videoId, streams)
            val downloadItems = streams.toDownloadItems(downloadData)
            for (downloadItem in downloadItems) {
                engine.startItem(downloadItem)
            }
        }
        return START_NOT_STICKY
    }

    private suspend fun storeVideoMetadata(videoId: String, streams: Streams) {
        val thumbnailTargetPath = getDownloadPath(DownloadHelper.THUMBNAIL_DIR, videoId)

        val download =
            Download(
                videoId,
                streams.title,
                streams.description,
                streams.uploader,
                streams.duration,
                streams.uploadTimestamp?.toLocalDate(),
                thumbnailTargetPath.toString(),
                streams.uploaderUrl,
                streams.views,
                streams.likes,
                streams.dislikes,
            )
        Database.downloadDao().insertDownload(download)

        for (chapter in streams.chapters) {
            val downloadChapter =
                DownloadChapter(
                    videoId = videoId,
                    name = chapter.title,
                    start = chapter.start,
                    thumbnailUrl = chapter.image,
                )
            Database.downloadDao().insertDownloadChapter(downloadChapter)
        }

        // asynchronously load the remaining metadata
        // this allows the main thread to already start the actual download items (i.e. video/audio)
        // while the thumbnail and SponsorBlock segments are loaded in the background
        serviceScope.launch(Dispatchers.IO) {
            downloadExtraVideoMetadata(videoId, streams.thumbnailUrl, thumbnailTargetPath)
        }
    }

    /** Download the thumbnail and SponsorBlock segments for the given [videoId]. */
    private suspend fun downloadExtraVideoMetadata(
        videoId: String,
        thumbnailUrl: String,
        thumbnailTargetPath: Path,
    ) {
        coroutineScope {
            launch {
                val segmentData =
                    try {
                        MediaServiceRepository.instance.getSegments(
                            videoId,
                            SponsorBlock.CATEGORIES,
                        )
                    } catch (e: Exception) {
                        Log.e(TAG(), "failed to download SponsorBlock segments for $videoId")
                        Log.e(TAG(), e.stackTraceToString())
                        return@launch
                    }

                Database.downloadDao()
                    .insertSponsorBlockSegments(
                        segmentData.segments.map { it.toDownloadSegment(videoId) },
                    )
            }

            launch {
                try {
                    ImageHelper.downloadImage(
                        this@DownloadService,
                        thumbnailUrl,
                        thumbnailTargetPath,
                    )
                } catch (e: Exception) {
                    Log.e(TAG(), "failed to download image $thumbnailUrl")
                    Log.e(TAG(), e.stackTraceToString())
                }
            }
        }
    }

    /** Resume download which may have been paused. */
    fun resume(id: Int) = engine.resume(id)

    /** Pause downloading job for given [id]. */
    fun pause(id: Int) = engine.pause(id)

    /** Check whether the file is downloading or not. */
    fun isDownloading(id: Int): Boolean = engine.isDownloading(id)

    private fun notifyForeground() {
        summaryNotificationBuilder =
            Builder(this, DOWNLOAD_CHANNEL_NAME)
                .setSmallIcon(R.drawable.ic_launcher_lockscreen)
                .setContentTitle(getString(R.string.downloading))
                .setForegroundServiceBehavior(NotificationCompat.FOREGROUND_SERVICE_IMMEDIATE)
                .setGroup(DownloadNotificationManager.DOWNLOAD_NOTIFICATION_GROUP)
                .setPriority(NotificationCompat.PRIORITY_LOW)
                .setOnlyAlertOnce(true)
                .setGroupSummary(true)

        ServiceCompat.startForeground(
            this,
            NotificationId.DOWNLOAD_IN_PROGRESS.id,
            summaryNotificationBuilder.build(),
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC
            } else {
                0
            },
        )
    }

    /** Get a [Path] from the corresponding download directory and the file name. */
    private fun getDownloadPath(directory: String, fileName: String): Path {
        return DownloadHelper.getDownloadDir(this, directory) / fileName
    }

    override fun onDestroy() {
        serviceScope.cancel()
        dispatcher.close()
        engine.clear()
        streamSource.clear()
        IS_DOWNLOAD_RUNNING = false
        sendBroadcast(Intent(ACTION_SERVICE_STOPPED))
        super.onDestroy()
    }

    override fun onBind(intent: Intent): IBinder {
        super.onBind(intent)
        intent.getIntArrayExtra("ids")?.forEach { engine.resume(it) }
        return binder
    }

    inner class LocalBinder : Binder() {
        fun getService(): DownloadService = this@DownloadService
    }

    /** [DownloadStreamSource] that caches loaded streams and surfaces load failures as toasts. */
    private inner class CachingStreamSource : DownloadStreamSource {
        private val cachedStreamsInfo: MutableMap<String, Streams> = mutableMapOf()

        @Suppress("TooGenericExceptionCaught") // Any extractor failure toasts and skips the item.
        override suspend fun loadStreams(videoId: String): Streams? {
            cachedStreamsInfo[videoId]?.let {
                return it
            }

            return try {
                withContext(Dispatchers.IO) { MediaServiceRepository.instance.getStreams(videoId) }
                    .also { cachedStreamsInfo[videoId] = it }
            } catch (e: Exception) {
                Log.e(TAG(), e.stackTraceToString())
                toastFromMainDispatcher(e.localizedMessage.orEmpty())
                null
            }
        }

        override fun transportContext(videoId: String): StreamTransportContext =
            MediaServiceRepository.instance.getStreamTransportContext(videoId)

        fun clear() = cachedStreamsInfo.clear()
    }

    companion object {
        const val ACTION_SERVICE_STARTED =
            "com.github.libretube.services.DownloadService.ACTION_SERVICE_STARTED"
        const val ACTION_SERVICE_STOPPED =
            "com.github.libretube.services.DownloadService.ACTION_SERVICE_STOPPED"
        const val ACTION_RESUME_ALL =
            "com.github.libretube.services.DownloadService.ACTION_RESUME_ALL"

        var IS_DOWNLOAD_RUNNING = false
    }
}
