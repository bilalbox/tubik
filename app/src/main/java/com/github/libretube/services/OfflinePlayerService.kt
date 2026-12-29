package com.github.libretube.services

import android.content.Intent
import android.os.Bundle
import android.util.Log
import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaItem.SubtitleConfiguration
import androidx.media3.common.MimeTypes
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.FileDataSource
import androidx.media3.exoplayer.source.MediaSource
import androidx.media3.exoplayer.source.MergingMediaSource
import androidx.media3.exoplayer.source.ProgressiveMediaSource
import androidx.media3.exoplayer.source.SingleSampleMediaSource
import com.github.libretube.R
import com.github.libretube.constants.IntentData
import com.github.libretube.db.DatabaseHolder.Database
import com.github.libretube.db.obj.DownloadWithItems
import com.github.libretube.domain.settings.AppSettings
import com.github.libretube.downloads.isReadyOnDisk
import com.github.libretube.downloads.nioPath
import com.github.libretube.enums.FileType
import com.github.libretube.extensions.TAG
import com.github.libretube.extensions.filterByTab
import com.github.libretube.extensions.parcelable
import com.github.libretube.extensions.setMetadata
import com.github.libretube.extensions.toAndroidUri
import com.github.libretube.extensions.toID
import com.github.libretube.extensions.toastFromMainDispatcher
import com.github.libretube.extensions.updateParameters
import com.github.libretube.helpers.value
import com.github.libretube.parcelable.PlayerData
import com.github.libretube.ui.activities.MainActivity
import com.github.libretube.ui.activities.NoInternetActivity
import com.github.libretube.util.AccessControl
import java.util.concurrent.TimeUnit
import kotlin.io.path.exists
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** A service to play downloaded audio in the background */
@OptIn(UnstableApi::class)
open class OfflinePlayerService : AbstractPlayerService() {
    override val isOfflinePlayer: Boolean = true
    private var noInternetService: Boolean = false

    private var downloadWithItems: DownloadWithItems? = null
    private lateinit var playerData: PlayerData
    private var startTimestampSeconds = 0L
    private val errorRecovery = OfflineErrorRecovery()

    private val playerListener =
        object : Player.Listener {
            override fun onPlaybackStateChanged(playbackState: Int) {
                if (playbackState == Player.STATE_ENDED) {
                    onVideoEnded()
                }
                if (playbackState == Player.STATE_READY) errorRecovery.onPlaying()

                // add video to watch history when playback starts
                if (playbackState == Player.STATE_READY) {
                    val item = downloadWithItems?.download?.toStreamItem() ?: return
                    val position = exoPlayer?.currentPosition ?: 0L
                    watchProgress.recordStart(item, position, isAudioOnlyPlayer)
                }
            }
        }

    override suspend fun onServiceCreated(args: Bundle) {
        if (args.isEmpty) return

        playerData = args.parcelable(IntentData.playerData)!!
        noInternetService = args.getBoolean(IntentData.noInternet, false)
        isAudioOnlyPlayer = args.getBoolean(IntentData.audioOnly, false)

        startTimestampSeconds = playerData.timestamp
        queue.open(keepsQueue = playerData.keepQueue)

        this.videoId = playerData.videoId ?: return

        playbackSession.openTrack(sessionToken, this.videoId)

        withContext(Dispatchers.Main.immediate) {
            exoPlayer?.removeListener(playerListener)
            exoPlayer?.addListener(playerListener)
            trackSelector?.updateParameters {
                setTrackTypeDisabled(C.TRACK_TYPE_VIDEO, isAudioOnlyPlayer)
            }
        }

        fillQueue()
    }

    /** A stuck or failed local file is prepared again where it stopped, instead of stopping. */
    override fun handlePlayerError(error: PlaybackException): Boolean {
        val download = downloadWithItems ?: return false
        val fileExists = download.downloadItems.any { it.nioPath.exists() }
        val retries = errorRecovery.shouldRetry(download.download.videoId, fileExists)
        if (retries) {
            Log.w(TAG(), "offline_player_error code=${error.errorCodeName}, preparing again")
            handler.post { exoPlayer?.prepare() }
        }
        return retries
    }

    override fun getIntentActivity(): Class<*> {
        return if (noInternetService) NoInternetActivity::class.java else MainActivity::class.java
    }

    /** Attempt to start an audio player with the given download items */
    override suspend fun startPlayback() {
        super.startPlayback()
        playbackSession.openTrack(sessionToken, videoId)
        // only for the video it was given for, not for those that follow
        val timestampSeconds = startTimestampSeconds
        startTimestampSeconds = 0L

        val downloadWithItems =
            withContext(Dispatchers.IO) {
                val found = Database.downloadDao().findById(videoId) ?: return@withContext null
                if (
                    !AccessControl.instance.snapshot().isChannelAllowed(found.download.uploaderUrl)
                ) {
                    toastFromMainDispatcher(R.string.channel_not_allowed)
                    return@withContext null
                }
                found
            }
                ?: run {
                    finishTransition()
                    if (!hasConnectedControllers()) requestStopService()
                    return
                }
        this.downloadWithItems = downloadWithItems
        playbackSession.bindTrack(
            sessionToken = sessionToken,
            videoId = videoId,
            channelId = downloadWithItems.download.uploaderUrl,
        )

        setCurrent(downloadWithItems.download.toStreamItem())

        withContext(Dispatchers.Main) {
            syncExoPlayerSpeed()
            setSponsorBlockSegments(
                downloadWithItems.downloadSponsorBlockSegments.map { it.toSegment() },
            )

            setMediaItem(downloadWithItems)

            // automatically start playback when using the audio player
            exoPlayer?.playWhenReady = AppSettings.PlayAutomatically.value || isAudioOnlyPlayer
            exoPlayer?.prepare()

            if (timestampSeconds > 0) {
                exoPlayer?.seekTo(TimeUnit.SECONDS.toMillis(timestampSeconds))
            } else {
                val resumeMs =
                    watchProgress.resumePositionMs(
                        videoId,
                        downloadWithItems.download.duration,
                        isAudioOnlyPlayer,
                    )
                if (resumeMs > 0L) exoPlayer?.seekTo(resumeMs)
            }
        }
    }

    private fun setMediaItem(downloadWithItems: DownloadWithItems) {
        val downloadFiles = downloadWithItems.downloadItems.filter { it.isReadyOnDisk() }

        val videoUri =
            downloadFiles.firstOrNull { it.type == FileType.VIDEO }?.nioPath?.toAndroidUri()
        val audioUri =
            downloadFiles.firstOrNull { it.type == FileType.AUDIO }?.nioPath?.toAndroidUri()
        val subtitleInfo = downloadFiles.firstOrNull { it.type == FileType.SUBTITLE }

        val videoSource = videoUri?.let { videoUri ->
            val videoItem =
                MediaItem.Builder().setUri(videoUri).setMetadata(downloadWithItems).build()

            ProgressiveMediaSource.Factory(FileDataSource.Factory()).createMediaSource(videoItem)
        }

        val audioSource = audioUri?.let { audioUri ->
            val audioItem =
                MediaItem.Builder().setUri(audioUri).setMetadata(downloadWithItems).build()

            ProgressiveMediaSource.Factory(FileDataSource.Factory()).createMediaSource(audioItem)
        }

        val subtitleSource = subtitleInfo?.let { subtitleInfo ->
            val subtitle =
                SubtitleConfiguration.Builder(subtitleInfo.nioPath.toAndroidUri())
                    .setMimeType(MimeTypes.APPLICATION_TTML)
                    .setLanguage(subtitleInfo.language ?: "en")
                    .build()

            @Suppress("DEPRECATION") // Media3 SingleSampleMediaSource for offline subtitles
            SingleSampleMediaSource.Factory(FileDataSource.Factory())
                .createMediaSource(subtitle, C.TIME_UNSET)
        }

        var mediaSource: MediaSource? = null
        listOfNotNull(videoSource, audioSource, subtitleSource).forEach { source ->
            val current = mediaSource
            mediaSource = if (current == null) source else MergingMediaSource(current, source)
        }

        val resolvedSource = mediaSource
        if (resolvedSource == null || isAudioOnlyPlayer && audioSource == null) {
            stopSelf()
            return
        }

        exoPlayer?.setMediaSource(resolvedSource)

        trackSelector?.updateParameters {
            setPreferredTextRoleFlags(C.ROLE_FLAG_CAPTION)
            setPreferredTextLanguage(subtitleInfo?.language ?: "en")
        }
    }

    /**
     * What the user started from is in the queue already, but only downloads can be played here. A
     * single video is followed by the other downloads.
     */
    private suspend fun fillQueue() {
        val tab = playerData.downloadTab
        if (tab == null && !playerData.keepQueue) return
        val downloads = withContext(Dispatchers.IO) { Database.downloadDao().getAll() }
        if (playerData.keepQueue) {
            val ids = downloads.mapTo(mutableSetOf()) { it.download.videoId }
            queue.edit { streams -> streams.filter { it.url?.toID() in ids } }
        } else if (tab != null) {
            val snapshot = withContext(Dispatchers.IO) { AccessControl.instance.snapshot() }
            val allowed = snapshot.filterDownloads(downloads.filterByTab(tab))
            queue.add(allowed.map { it.download.toStreamItem() })
        }
    }

    /** Stop the service when app is removed from the task manager. */
    override fun onTaskRemoved(rootIntent: Intent?) {
        super.onTaskRemoved(rootIntent)
    }
}
