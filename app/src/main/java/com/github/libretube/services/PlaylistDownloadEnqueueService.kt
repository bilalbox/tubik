package com.github.libretube.services

import android.app.Notification
import android.app.NotificationManager
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.getSystemService
import androidx.lifecycle.LifecycleService
import androidx.lifecycle.lifecycleScope
import com.github.libretube.LibreTubeApp.Companion.PLAYLIST_DOWNLOAD_ENQUEUE_CHANNEL_NAME
import com.github.libretube.R
import com.github.libretube.api.MediaServiceRepository
import com.github.libretube.api.PlaylistsHelper
import com.github.libretube.api.obj.PipedStream
import com.github.libretube.constants.IntentData
import com.github.libretube.db.DatabaseHolder
import com.github.libretube.downloads.PlaylistDownloadCoordinator
import com.github.libretube.downloads.PlaylistDownloadHooks
import com.github.libretube.downloads.PlaylistVideoEnqueueStatus
import com.github.libretube.enums.NotificationId
import com.github.libretube.enums.PlaylistType
import com.github.libretube.extensions.getWhileDigit
import com.github.libretube.extensions.serializableExtra
import com.github.libretube.extensions.toastFromMainDispatcher
import com.github.libretube.helpers.DownloadHelper
import com.github.libretube.helpers.ImageHelper
import com.github.libretube.parcelable.DownloadData
import java.nio.file.Path
import kotlin.io.path.Path
import kotlin.io.path.div
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class PlaylistDownloadEnqueueService : LifecycleService() {
    private lateinit var nManager: NotificationManager

    private lateinit var playlistId: String
    private lateinit var playlistType: PlaylistType
    private var playlistName: String? = null
    private var maxVideoQuality: Int? = null
    private var maxAudioQuality: Int? = null
    private var audioLanguage: String? = null
    private var captionLanguage: String? = null
    private var amountOfVideos = 0
    private var amountOfVideosDone = 0

    /** Only touched on the main thread. */
    private var activeRequests = 0

    override fun onCreate() {
        super.onCreate()

        ServiceCompat.startForeground(
            this,
            NotificationId.ENQUEUE_PLAYLIST_DOWNLOAD.id,
            buildNotification(),
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC
            } else {
                0
            },
        )
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        super.onStartCommand(intent, flags, startId)
        if (intent == null) {
            if (activeRequests == 0) stopSelf()
            return START_NOT_STICKY
        }
        nManager = getSystemService()!!

        playlistId = intent.getStringExtra(IntentData.playlistId)!!
        playlistName = intent.getStringExtra(IntentData.playlistName)!!
        playlistType = intent.serializableExtra(IntentData.playlistType)!!
        maxVideoQuality = intent.getIntExtra(IntentData.maxVideoQuality, 0).takeIf { it != 0 }
        maxAudioQuality = intent.getIntExtra(IntentData.maxAudioQuality, 0).takeIf { it != 0 }
        captionLanguage = intent.getStringExtra(IntentData.captionLanguage)
        audioLanguage = intent.getStringExtra(IntentData.audioLanguage)

        nManager.notify(NotificationId.ENQUEUE_PLAYLIST_DOWNLOAD.id, buildNotification())

        activeRequests++
        lifecycleScope.launch {
            try {
                withContext(Dispatchers.IO) { enqueuePlaylist() }
            } finally {
                // not when the counts match: the Allowlist can hide some of the playlist's videos
                activeRequests--
                if (activeRequests == 0) stopSelf()
            }
        }

        return START_NOT_STICKY
    }

    private suspend fun enqueuePlaylist() {
        val dao = DatabaseHolder.Database.downloadDao()
        val coordinator =
            PlaylistDownloadCoordinator(
                PlaylistDownloadHooks(
                    fetchPlaylist = { id, type ->
                        if (type == PlaylistType.PRIVATE) {
                            PlaylistsHelper.getPlaylist(id, PlaylistType.PRIVATE)
                        } else {
                            MediaServiceRepository.instance.getPlaylist(id)
                        }
                    },
                    fetchNextPage = { id, nextPage ->
                        MediaServiceRepository.instance.getPlaylistNextPage(id, nextPage)
                    },
                    insertPlaylist = dao::insertPlaylist,
                    insertCrossRef = dao::insertPlaylistVideoConnection,
                    prepareThumbnailPath = { id ->
                        getDownloadPath(DownloadHelper.PLAYLIST_THUMBNAIL_DIR, id).toString()
                    },
                    downloadThumbnail = { url, path ->
                        CoroutineScope(Dispatchers.IO).launch {
                            ImageHelper.downloadImage(
                                this@PlaylistDownloadEnqueueService,
                                url,
                                Path(path),
                            )
                        }
                    },
                    enqueueVideo = ::enqueueVideo,
                    onPlaylistLoaded = { total ->
                        amountOfVideos = total
                        notifyProgress()
                    },
                    onVideoProcessed = { done ->
                        amountOfVideosDone = done
                        notifyProgress()
                    },
                    onPageFailure = { toastFromMainDispatcher(R.string.unknown_error) },
                ),
            )
        runCatching { coordinator.enqueue(playlistId, playlistType) }
            .onFailure { error ->
                if (error is CancellationException) throw error
                toastFromMainDispatcher(error.localizedMessage.orEmpty())
            }
    }

    private suspend fun enqueueVideo(videoId: String): PlaylistVideoEnqueueStatus {
        if (DatabaseHolder.Database.downloadDao().exists(videoId)) {
            return PlaylistVideoEnqueueStatus.ALREADY_DOWNLOADED
        }
        val videoInfo = runCatching {
            MediaServiceRepository.instance.getStreams(videoId)
        }
            .getOrNull()
        return if (videoInfo == null) {
            PlaylistVideoEnqueueStatus.FAILED
        } else {
            val videoStream = getStream(videoInfo.videoStreams, maxVideoQuality)
            val audioStream = getStream(videoInfo.audioStreams, maxAudioQuality)

            val downloadData =
                DownloadData(
                    videoId = videoId,
                    videoFormat = videoStream?.format,
                    videoQuality = videoStream?.quality,
                    audioFormat = audioStream?.format,
                    audioQuality = audioStream?.quality,
                    audioLanguage =
                        audioLanguage.takeIf {
                            videoInfo.audioStreams.any { it.audioTrackLocale == audioLanguage }
                        },
                    subtitleCode =
                        captionLanguage.takeIf {
                            videoInfo.subtitles.any { it.code == captionLanguage }
                        },
                )
            DownloadHelper.startDownloadService(this, downloadData)
            PlaylistVideoEnqueueStatus.STARTED
        }
    }

    private fun notifyProgress() {
        nManager.notify(NotificationId.ENQUEUE_PLAYLIST_DOWNLOAD.id, buildNotification())
    }

    private fun buildNotification(): Notification {
        return NotificationCompat.Builder(this, PLAYLIST_DOWNLOAD_ENQUEUE_CHANNEL_NAME)
            .setSmallIcon(R.drawable.ic_download)
            .setContentTitle(
                getString(R.string.enqueueing_playlist_download, playlistName ?: "..."),
            )
            .setProgress(amountOfVideos, amountOfVideosDone, false)
            .setOnlyAlertOnce(true)
            .build()
    }

    private fun getStream(streams: List<PipedStream>, maxQuality: Int?): PipedStream? {
        val maxStreamQuality = maxQuality ?: return null

        // sort streams by their quality/bitrate
        val sortedStreams = streams.sortedBy { it.quality.getWhileDigit() }

        // return the last item below the maximum quality - or if there's none - the stream with
        // the lowest quality available
        return sortedStreams.lastOrNull { it.quality.getWhileDigit()!! <= maxStreamQuality }
            ?: sortedStreams.firstOrNull()
    }

    @Suppress("SameParameterValue")
    private fun getDownloadPath(directory: String, fileName: String): Path {
        return DownloadHelper.getDownloadDir(this, directory) / fileName
    }

    override fun onDestroy() {
        ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
        stopSelf()

        super.onDestroy()
    }
}
