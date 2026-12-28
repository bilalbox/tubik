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
import com.github.libretube.db.DatabaseHelper
import com.github.libretube.db.DatabaseHolder.Database
import com.github.libretube.db.obj.Download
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
import com.github.libretube.extensions.toastFromMainDispatcher
import com.github.libretube.extensions.updateParameters
import com.github.libretube.helpers.value
import com.github.libretube.parcelable.PlayerData
import com.github.libretube.repo.UserDataRepository
import com.github.libretube.shared.ui.downloads.DownloadTab
import com.github.libretube.shared.ui.downloads.sortedByDownloadSort
import com.github.libretube.ui.activities.MainActivity
import com.github.libretube.ui.activities.NoInternetActivity
import com.github.libretube.util.AccessControl
import com.github.libretube.util.AllowedSnapshot
import com.github.libretube.util.PlayingQueue
import com.github.libretube.util.normalizeChannelId
import java.util.concurrent.TimeUnit
import kotlin.io.path.exists
import kotlin.random.Random
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

internal fun selectAllowedShuffleDownloadId(
    downloads: List<Download>,
    snapshot: AllowedSnapshot,
    random: Random = Random.Default,
): String? =
    downloads.filter { snapshot.isChannelAllowed(it.uploaderUrl) }.randomOrNull(random)?.videoId

/** A service to play downloaded audio in the background */
@OptIn(UnstableApi::class)
open class OfflinePlayerService : AbstractPlayerService() {
    override val isOfflinePlayer: Boolean = true
    private var noInternetService: Boolean = false

    private var downloadWithItems: DownloadWithItems? = null
    private lateinit var playerData: PlayerData
    private val errorRecovery = OfflineErrorRecovery()

    private val playerListener =
        object : Player.Listener {
            override fun onPlaybackStateChanged(playbackState: Int) {
                if (playbackState == Player.STATE_ENDED) {
                    playNextVideo()
                }
                if (playbackState == Player.STATE_READY) errorRecovery.onPlaying()

                // add video to watch history when playback starts
                if (playbackState == Player.STATE_READY && AppSettings.WatchHistory.value) {
                    val watchHistoryEntry =
                        downloadWithItems
                            ?.download
                            ?.toStreamItem()
                            ?.toWatchHistoryEntry(exoPlayer?.currentPosition) ?: return

                    serviceScope.launch(Dispatchers.IO) {
                        runCatching {
                            UserDataRepository.instance.addToWatchHistory(
                                watchHistoryEntry,
                            )
                        }
                    }
                }
            }
        }

    override suspend fun onServiceCreated(args: Bundle) {
        if (args.isEmpty) return

        playerData = args.parcelable(IntentData.playerData)!!
        noInternetService = args.getBoolean(IntentData.noInternet, false)
        isAudioOnlyPlayer = args.getBoolean(IntentData.audioOnly, false)

        PlayingQueue.clear()

        this.videoId =
            if (playerData.shuffle) {
                withContext(Dispatchers.IO) {
                    val snapshot = AccessControl.instance.snapshot()
                    val candidates =
                        if (playerData.downloadTab == DownloadTab.PLAYLIST) {
                            Database.downloadDao()
                                .getDownloadPlaylistById(playerData.playlistId!!)
                                .downloadVideos
                        } else {
                            Database.downloadDao()
                                .getAll()
                                .filterByTab(playerData.downloadTab!!)
                                .map { it.download }
                        }
                    selectAllowedShuffleDownloadId(candidates, snapshot)
                }
            } else {
                playerData.videoId
            } ?: return

        playbackSession.bindTrack(
            sessionToken = sessionToken,
            videoId = this.videoId,
            channelId = normalizeChannelId(playerData.channelId),
        )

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
        playbackSession.bindTrack(
            sessionToken = sessionToken,
            videoId = videoId,
            channelId =
                normalizeChannelId(PlayingQueue.getCurrent()?.uploaderUrl, playerData.channelId),
        )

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
            channelId = normalizeChannelId(downloadWithItems.download.uploaderUrl),
        )

        PlayingQueue.updateCurrent(downloadWithItems.download.toStreamItem())

        withContext(Dispatchers.Main) {
            syncExoPlayerSpeed()
            setSponsorBlockSegments(
                downloadWithItems.downloadSponsorBlockSegments.map { it.toSegment() },
            )

            setMediaItem(downloadWithItems)

            // automatically start playback when using the audio player
            exoPlayer?.playWhenReady = AppSettings.PlayAutomatically.value || isAudioOnlyPlayer
            exoPlayer?.prepare()

            if (playerData.timestamp > 0) {
                exoPlayer?.seekTo(TimeUnit.SECONDS.toMillis(playerData.timestamp))
            } else if (watchPositionsEnabled) {
                DatabaseHelper.getWatchPosition(videoId)?.let {
                    if (
                        !DatabaseHelper.isVideoWatched(
                            it,
                            downloadWithItems.download.duration,
                        )
                    )
                        exoPlayer?.seekTo(it)
                }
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

    private suspend fun fillQueue() {
        val tab = playerData.downloadTab ?: return
        val snapshot = withContext(Dispatchers.IO) { AccessControl.instance.snapshot() }
        if (tab == DownloadTab.PLAYLIST) {
            val playlistId = playerData.playlistId ?: return
            var videos =
                withContext(Dispatchers.IO) {
                        Database.downloadDao().getDownloadPlaylistById(playlistId)
                    }
                    .downloadVideos
                    .filter { snapshot.isChannelAllowed(it.uploaderUrl) }

            if (playerData.shuffle && videos.any { it.videoId == videoId })
                videos =
                    listOf(videos.first { it.videoId == videoId }) +
                        videos.filter { it.videoId != videoId }.shuffled()
            else if (playerData.downloadSortingOrder != null)
                videos = videos.sortedByDownloadSort(playerData.downloadSortingOrder!!)
            PlayingQueue.setStreams(videos.map { it.toStreamItem() })
        } else {
            var downloads =
                withContext(Dispatchers.IO) {
                        Database.downloadDao().getAll()
                    }
                    .filterByTab(tab)
                    .map { it.download }
                    .filter { snapshot.isChannelAllowed(it.uploaderUrl) }

            if (playerData.shuffle) downloads = downloads.shuffled()
            else if (playerData.downloadSortingOrder != null)
                downloads = downloads.sortedByDownloadSort(playerData.downloadSortingOrder!!)

            PlayingQueue.add(*downloads.map { it.toStreamItem() }.toTypedArray())
        }
    }

    /** Stop the service when app is removed from the task manager. */
    override fun onTaskRemoved(rootIntent: Intent?) {
        super.onTaskRemoved(rootIntent)
    }
}
