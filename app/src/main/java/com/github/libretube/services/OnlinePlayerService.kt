package com.github.libretube.services

import android.net.Uri
import android.os.Bundle
import android.util.Log
import androidx.core.net.toUri
import androidx.media3.common.C
import androidx.media3.common.Format
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaItem.SubtitleConfiguration
import androidx.media3.common.MimeTypes
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.exoplayer.dash.DashMediaSource
import androidx.media3.exoplayer.hls.HlsMediaSource
import androidx.media3.exoplayer.source.MediaSource
import androidx.media3.exoplayer.source.MergingMediaSource
import androidx.media3.exoplayer.source.ProgressiveMediaSource
import androidx.media3.extractor.ExtractorsFactory
import androidx.media3.extractor.text.DefaultSubtitleParserFactory
import androidx.media3.extractor.text.SubtitleExtractor
import com.github.libretube.R
import com.github.libretube.api.ChannelNotAllowedException
import com.github.libretube.api.SubscriptionHelper
import com.github.libretube.api.obj.Streams
import com.github.libretube.api.obj.toFeedItem
import com.github.libretube.constants.IntentData
import com.github.libretube.domain.QueueSource
import com.github.libretube.domain.settings.AppSettings
import com.github.libretube.extensions.TAG
import com.github.libretube.extensions.parcelable
import com.github.libretube.extensions.setMetadata
import com.github.libretube.extensions.toastFromMainDispatcher
import com.github.libretube.extensions.toastFromMainThread
import com.github.libretube.extensions.updateParameters
import com.github.libretube.helpers.PlayerHelper
import com.github.libretube.helpers.PlayerHelper.getSubtitleRoleFlags
import com.github.libretube.helpers.value
import com.github.libretube.parcelable.PlayerData
import com.github.libretube.player.PlaybackSource
import com.github.libretube.player.PlaybackStreamResolver
import com.github.libretube.player.RecoveryStep
import com.github.libretube.player.ResolvedPlaybackStream
import com.github.libretube.player.SabrMediaSource
import com.github.libretube.player.StreamRecovery
import com.github.libretube.player.asStreamRecoveryError
import com.github.libretube.player.isPlayableDashAudio
import com.github.libretube.player.isPlayableDashVideo
import com.github.libretube.player.manifest.SabrManifest
import com.github.libretube.util.YoutubeHlsPlaylistParser
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Loads the selected videos audio in background mode with a notification area. */
@androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
open class OnlinePlayerService : AbstractPlayerService() {
    override val isOfflinePlayer: Boolean = false

    private var startTimestampSeconds: Long? = null

    private var currentStream: ResolvedPlaybackStream? = null
    private val streams: Streams?
        get() = currentStream?.streams

    // Null while idle; set while a new video's metadata is loading.
    private var fetchVideoInfoJob: Job? = null
    private var refreshStreamJob: Job? = null
    private val streamResolver = PlaybackStreamResolver()
    private val recovery = StreamRecovery()

    private var hasPlaybackStarted = false
    private val playerListener =
        object : Player.Listener {
            override fun onPlaybackStateChanged(playbackState: Int) {
                when (playbackState) {
                    Player.STATE_ENDED -> {
                        onVideoEnded(streams?.relatedStreams.orEmpty())
                    }
                    Player.STATE_IDLE -> {
                        if (
                            recovery.isDoneWhenIdle(
                                error = exoPlayer?.playerError.asStreamRecoveryError(),
                                isTransitioning = isTransitioning,
                                hasPlaybackStarted = hasPlaybackStarted,
                                hasConnectedControllers = hasConnectedControllers(),
                            )
                        ) {
                            requestStopService()
                        }
                    }
                    Player.STATE_BUFFERING -> {
                        // the user pressed play after a stream was lost
                        if (recovery.hasGivenUp) recovery.reset()
                    }
                    Player.STATE_READY -> {
                        hasPlaybackStarted = true
                        recovery.onRecovered()
                        // Only now: a video that has merely buffered can't be called watched.
                        val item = streams?.toStreamItem(videoId) ?: return
                        val position = exoPlayer?.currentPosition ?: 0L
                        watchProgress.recordStart(item, position, isAudioOnlyPlayer)
                    }
                }
            }
        }

    override suspend fun onServiceCreated(args: Bundle) {
        val playerData = args.parcelable<PlayerData>(IntentData.playerData)
        if (playerData == null) {
            requestStopService()
            return
        }
        isAudioOnlyPlayer = args.getBoolean(IntentData.audioOnly)
        hasPlaybackStarted = false

        // get the intent arguments
        videoId = playerData.videoId!!
        recovery.reset()
        playbackSession.openTrack(sessionToken, videoId)
        startTimestampSeconds = playerData.timestamp

        queue.open(
            QueueSource.of(playerData.playlistId, playerData.channelId),
            keepsQueue = playerData.keepQueue,
        )

        withContext(Dispatchers.Main.immediate) {
            exoPlayer?.removeListener(playerListener)
            exoPlayer?.addListener(playerListener)
            trackSelector?.updateParameters {
                setTrackTypeDisabled(C.TRACK_TYPE_VIDEO, isAudioOnlyPlayer)
            }
        }
    }

    override suspend fun startPlayback() {
        super.startPlayback()
        hasPlaybackStarted = false

        playbackSession.openTrack(sessionToken, videoId)
        recovery.reset()
        refreshStreamJob?.cancel()
        refreshStreamJob = null

        val timestampMs = startTimestampSeconds?.times(1000) ?: 0L
        startTimestampSeconds = null

        // stop any previous task for loading video info
        fetchVideoInfoJob?.cancelAndJoin()

        // start loading the video info while keeping a reference to the job
        // so that it can be canceled once a different video is loaded
        val job = serviceScope.launch {
            val loaded =
                withContext(Dispatchers.IO) {
                    try {
                        streamResolver.resolve(videoId)
                    } catch (_: ChannelNotAllowedException) {
                        toastFromMainDispatcher(R.string.channel_not_allowed)
                        return@withContext null
                    } catch (e: Exception) {
                        Log.e(TAG(), e.stackTraceToString())
                        toastFromMainDispatcher(e.localizedMessage.orEmpty())
                        return@withContext null
                    }
                }
                    ?: run {
                        finishTransition()
                        if (queue.streams.isEmpty() && !hasConnectedControllers())
                            requestStopService()
                        return@launch
                    }
            currentStream = loaded

            val streamItem = streams?.toStreamItem(videoId)
            playbackSession.bindTrack(
                sessionToken = sessionToken,
                videoId = videoId,
                channelId = streamItem?.uploaderUrl,
                category = streams?.category,
            )

            streamItem?.let {
                setCurrent(it)

                // update feed item with newer information, e.g. more up-to-date views
                SubscriptionHelper.submitFeedItemChange(it.toFeedItem())
            }

            launch { loadSegments(isDownload = false) }

            try {
                withContext(Dispatchers.Main) {
                    if (isServiceDestroyed || exoPlayer == null) return@withContext
                    syncExoPlayerSpeed()
                    if (setStreamSource()) {
                        configurePlayer(timestampMs)
                    } else {
                        finishTransition()
                        if (queue.streams.isEmpty() && !hasConnectedControllers())
                            requestStopService()
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                finishTransition()
                Log.e(TAG(), e.stackTraceToString())
                toastFromMainDispatcher(e.localizedMessage.orEmpty())
                if (queue.streams.isEmpty() && !hasConnectedControllers()) requestStopService()
            }
        }

        fetchVideoInfoJob = job
        job.join()
        if (fetchVideoInfoJob === job) {
            fetchVideoInfoJob = null
        }
    }

    private fun configurePlayer(seekToPositionMs: Long) {
        // seek to the previous position if available
        if (seekToPositionMs != 0L) {
            exoPlayer?.seekTo(seekToPositionMs)
        } else {
            val targetVideoId = videoId
            val targetDuration = streams?.duration
            serviceScope.launch {
                val resumeMs =
                    watchProgress.resumePositionMs(targetVideoId, targetDuration, isAudioOnlyPlayer)
                if (resumeMs > 0L && videoId == targetVideoId) exoPlayer?.seekTo(resumeMs)
            }
        }

        exoPlayer?.apply {
            // automatically start playback when using the audio player
            playWhenReady = AppSettings.PlayAutomatically.value || isAudioOnlyPlayer
            prepare()
        }
    }

    override fun navigateVideo(videoId: String) {
        currentStream = null
        refreshStreamJob?.cancel()
        refreshStreamJob = null
        playbackSession.openTrack(sessionToken, videoId)

        super.navigateVideo(videoId)
    }

    override fun handlePlayerError(error: PlaybackException): Boolean {
        val lostVideoId = currentVideoIdOrNull() ?: return false
        val step = recovery.onError(error.asStreamRecoveryError())
        Log.w(TAG(), "player_error videoId=$lostVideoId code=${error.errorCodeName} step=$step")
        if (step == RecoveryStep.RETRY) return false

        val positionMs = exoPlayer?.currentPosition ?: 0L
        val playWhenReady = exoPlayer?.playWhenReady ?: true
        refreshStreamJob?.cancel()
        refreshStreamJob = serviceScope.launch {
            val fresh = loadAgain(lostVideoId) ?: return@launch
            if (currentVideoIdOrNull() == lostVideoId) reopen(fresh, positionMs, playWhenReady)
        }
        return true
    }

    /**
     * Renewing a link and reopening the video are the same here, as the player finds the position
     * by time and not by byte.
     *
     * @return null if there is nothing left to try
     */
    private suspend fun loadAgain(videoId: String): ResolvedPlaybackStream? {
        while (true) {
            try {
                return withContext(Dispatchers.IO) {
                    streamResolver.resolveFresh(videoId, recovery.avoidsDirectLinks)
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.e(TAG(), e.stackTraceToString())
                if (recovery.onError(e) != RecoveryStep.RETRY) continue
                finishTransition()
                toastFromMainDispatcher(e.localizedMessage.orEmpty())
                if (!hasConnectedControllers()) requestStopService()
                return null
            }
        }
    }

    private fun reopen(fresh: ResolvedPlaybackStream, positionMs: Long, playWhenReady: Boolean) {
        currentStream = fresh
        if (!setStreamSource()) {
            recovery.onError(null)
            finishTransition()
            return
        }
        exoPlayer?.let {
            // a live stream goes on where it is now
            if (positionMs > 0L && !fresh.streams.isLive) it.seekTo(positionMs)
            it.playWhenReady = playWhenReady
            it.prepare()
        }
    }

    override fun onDestroy() {
        fetchVideoInfoJob?.cancel()
        fetchVideoInfoJob = null
        refreshStreamJob?.cancel()
        refreshStreamJob = null
        super.onDestroy()
    }

    /** Sets the [MediaItem] with the resolved [currentStream] into the [exoPlayer] */
    private fun setStreamSource(): Boolean {
        val resolved = currentStream ?: return false
        val streams = resolved.streams
        val transportContext = resolved.transportContext
        val cachingDataSourceFactory by lazy {
            PlayerHelper.getCachingDataSourceFactory(this, transportContext)
        }

        when (val source = resolved.source) {
            PlaybackSource.GeneratedDash,
            is PlaybackSource.RemoteDash -> {
                val dashUri =
                    if (source is PlaybackSource.RemoteDash) {
                        source.url.toUri()
                    } else {
                        val playable =
                            streams.copy(
                                videoStreams =
                                    streams.videoStreams.filter { it.isPlayableDashVideo() },
                                audioStreams =
                                    streams.audioStreams.filter { it.isPlayableDashAudio() },
                            )
                        PlayerHelper.createDashSource(playable, this)
                    }
                val mediaItem = createMediaItem(dashUri, MimeTypes.APPLICATION_MPD, streams)
                val dashMediaSource =
                    DashMediaSource.Factory(cachingDataSourceFactory).createMediaSource(mediaItem)
                exoPlayer?.setMediaSource(dashMediaSource)
                return true
            }
            // SABR fallback. Livestreams never select this; the player has no SABR live support.
            PlaybackSource.Sabr -> {
                val sabrUrl = streams.serverAbrStreamingUrl ?: return false
                val sabrMediaSourceFactory =
                    SabrMediaSource.Factory(SabrManifest(videoId, streams), transportContext)
                val mediaItem = createMediaItem(sabrUrl.toUri(), "application/vnd.yt-ump", streams)
                val mediaSource = sabrMediaSourceFactory.createMediaSource(mediaItem)
                val mediaSources =
                    listOf<MediaSource>(mediaSource) +
                        streams.subtitles.mapNotNull { subtitle ->
                            val subtitleUrl =
                                subtitle.url?.takeIf { it.isNotBlank() } ?: return@mapNotNull null
                            val format =
                                Format.Builder()
                                    .setSampleMimeType(subtitle.mimeType)
                                    .setLanguage(subtitle.code)
                                    .setRoleFlags(getSubtitleRoleFlags(subtitle))
                                    .build()
                            val subtitleParserFactory = DefaultSubtitleParserFactory()
                            val extractorsFactory = ExtractorsFactory {
                                arrayOf(
                                    SubtitleExtractor(
                                        subtitleParserFactory.create(format),
                                        format,
                                    ),
                                )
                            }
                            val progressiveMediaSourceFactory =
                                ProgressiveMediaSource.Factory(
                                        cachingDataSourceFactory,
                                        extractorsFactory,
                                    )
                                    .setLoadOnlySelectedTracks(true)
                            try {
                                // `enableLazyLoadingWithSingleTrack` is private
                                val method =
                                    ProgressiveMediaSource.Factory::class
                                        .java
                                        .getDeclaredMethod(
                                            "enableLazyLoadingWithSingleTrack",
                                            Int::class.java,
                                            Format::class.java,
                                        )
                                method.isAccessible = true
                                method.invoke(
                                    progressiveMediaSourceFactory,
                                    SubtitleExtractor.TRACK_ID,
                                    format
                                        .buildUpon()
                                        .setSampleMimeType(MimeTypes.APPLICATION_MEDIA3_CUES)
                                        .setCodecs(format.sampleMimeType)
                                        .setCueReplacementBehavior(
                                            subtitleParserFactory.getCueReplacementBehavior(
                                                format,
                                            ),
                                        )
                                        .build(),
                                )
                            } catch (e: Exception) {
                                Log.w(
                                    this::class.simpleName,
                                    "failed to set subtitle lazy-loading: ${e.stackTrace}",
                                )
                            }
                            progressiveMediaSourceFactory.createMediaSource(
                                MediaItem.fromUri(subtitleUrl),
                            )
                        }

                exoPlayer?.setMediaSource(MergingMediaSource(*mediaSources.toTypedArray()))
                return true
            }
            is PlaybackSource.Hls -> {
                val mediaItem =
                    createMediaItem(source.url.toUri(), MimeTypes.APPLICATION_M3U8, streams)
                val mediaSource =
                    HlsMediaSource.Factory(cachingDataSourceFactory)
                        .setPlaylistParserFactory(YoutubeHlsPlaylistParser.Factory())
                        .setAllowChunklessPreparation(true)
                        .createMediaSource(mediaItem)
                exoPlayer?.setMediaSource(mediaSource)
                return true
            }
            is PlaybackSource.Progressive -> {
                val mime =
                    streams.videoStreams.firstOrNull { it.url == source.url }?.mimeType
                        ?: MimeTypes.VIDEO_MP4
                val mediaItem = createMediaItem(source.url.toUri(), mime, streams)
                exoPlayer?.setMediaSource(
                    ProgressiveMediaSource.Factory(cachingDataSourceFactory)
                        .createMediaSource(mediaItem),
                )
                return true
            }
            PlaybackSource.None -> {
                toastFromMainThread(R.string.unknown_error)
                return false
            }
        }
    }

    private fun getSubtitleConfigs(): List<SubtitleConfiguration> =
        streams
            ?.subtitles
            ?.mapNotNull { subtitle ->
                val url = subtitle.url?.takeIf { it.isNotBlank() } ?: return@mapNotNull null
                val roleFlags = getSubtitleRoleFlags(subtitle)
                SubtitleConfiguration.Builder(url.toUri())
                    .setRoleFlags(roleFlags)
                    .setLanguage(subtitle.code)
                    .setMimeType(subtitle.mimeType)
                    .build()
            }
            .orEmpty()

    private fun createMediaItem(uri: Uri, mimeType: String, streams: Streams): MediaItem {
        val builder =
            MediaItem.Builder()
                .setUri(uri)
                .setMimeType(mimeType)
                .setSubtitleConfigurations(getSubtitleConfigs())
                .setMetadata(streams, videoId)

        if (streams.isLive) {
            builder.setLiveConfiguration(
                MediaItem.LiveConfiguration.Builder()
                    .setTargetOffsetMs(8_000)
                    .setMinOffsetMs(4_000)
                    .setMaxOffsetMs(15_000)
                    .setMinPlaybackSpeed(0.97f)
                    .setMaxPlaybackSpeed(1.03f)
                    .build(),
            )
        }
        return builder.build()
    }
}
