package com.github.libretube.helpers

import android.content.Context
import android.os.Looper
import android.util.Log
import androidx.annotation.OptIn
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.PlaybackParameters
import androidx.media3.database.StandaloneDatabaseProvider
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.datasource.cache.CacheDataSource
import androidx.media3.datasource.cache.LeastRecentlyUsedCacheEvictor
import androidx.media3.datasource.cache.SimpleCache
import androidx.media3.exoplayer.DefaultLoadControl
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.Renderer
import androidx.media3.exoplayer.audio.AudioSink
import androidx.media3.exoplayer.audio.DefaultAudioSink
import androidx.media3.exoplayer.audio.DefaultAudioTrackBufferSizeProvider
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.exoplayer.text.TextOutput
import androidx.media3.exoplayer.text.TextRenderer
import androidx.media3.exoplayer.trackselection.DefaultTrackSelector
import androidx.media3.exoplayer.upstream.DefaultAllocator
import com.github.libretube.BuildConfig
import com.github.libretube.domain.settings.AppSettings
import com.github.libretube.player.MediaCacheKeyFactory
import com.github.libretube.player.MusicRemovalAudioProcessor
import com.github.libretube.player.MusicRemovalAudioSink
import com.github.libretube.player.NativeMusicRemovalConfig
import com.github.libretube.player.NativeMusicRemovalEngine
import com.github.libretube.player.OkHttpMediaDataSource
import com.github.libretube.player.OrtSpeechRuntime
import com.github.libretube.player.PlaybackSession
import com.github.libretube.player.StreamTransportContext
import com.github.libretube.player.SyncTrace
import java.io.File
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

/** Builds the player and its data sources, buffers and audio pipeline. */
@OptIn(androidx.media3.common.util.UnstableApi::class)
object PlayerFactory {
    const val MINIMUM_BUFFER_DURATION = 1000 * 10 // 10s
    private const val MILLIS_PER_SECOND = 1_000
    const val MAX_BUFFER_DURATION_MS = 50_000 // 50s cap for in-memory forward buffer
    const val MAX_BACK_BUFFER_DURATION_MS =
        30_000 // 30s in-memory back-buffer; longer rewinds use disk cache
    const val TARGET_BUFFER_BYTES = 32 * 1024 * 1024 // 32 MB target heap buffer
    const val MAX_DISK_CACHE_BYTES = 128L * 1024L * 1024L // 128 MB LRU disk cache
    private const val SYNC_TRACE_TAG = "SyncTrace"

    private fun createRendererFactory(
        context: Context,
        playbackSession: PlaybackSession,
        sessionTokenProvider: () -> Long,
    ): DefaultRenderersFactory {
        val appContext = context.applicationContext ?: context
        CoroutineScope(Dispatchers.Default).launch {
            OrtSpeechRuntime.warmup(appContext)
        }
        val renderersFactory =
            object : DefaultRenderersFactory(context) {
                @OptIn(androidx.media3.common.util.ExperimentalApi::class)
                override fun buildTextRenderers(
                    context: Context,
                    output: TextOutput,
                    outputLooper: Looper,
                    extensionRendererMode: Int,
                    out: ArrayList<Renderer>,
                ) {
                    super.buildTextRenderers(
                        context,
                        output,
                        outputLooper,
                        extensionRendererMode,
                        out,
                    )
                    @Suppress("DEPRECATION")
                    (out.lastOrNull() as? TextRenderer)?.experimentalSetLegacyDecodingEnabled(true)
                }

                override fun buildAudioSink(
                    context: Context,
                    enableFloatOutput: Boolean,
                    enableAudioTrackPlaybackParams: Boolean,
                ): AudioSink {
                    val engine =
                        NativeMusicRemovalEngine(
                            modelBlobsProvider = { OrtSpeechRuntime.loadModelBlobs(context) },
                            config =
                                NativeMusicRemovalConfig(
                                    logWarn = { tag, message -> android.util.Log.w(tag, message) },
                                    deviceLabel = {
                                        "${android.os.Build.MANUFACTURER.orEmpty()} ${android.os.Build.MODEL.orEmpty()}"
                                            .trim()
                                            .ifEmpty { "Unknown Device" }
                                    },
                                ),
                        )
                    val processor =
                        MusicRemovalAudioProcessor(
                            engine = engine,
                            isMusicRemovalEnabled = {
                                playbackSession.isMusicRemovalEnabledForSession(
                                    sessionTokenProvider(),
                                )
                            },
                            playbackSpeedProvider = {
                                playbackSession.effectiveSpeedForSession(sessionTokenProvider())
                            },
                            outputWaitTimeoutMs = 0L,
                            onOverloadMuteChanged = { muted ->
                                playbackSession.setOverloadMuted(sessionTokenProvider(), muted)
                            },
                            // Plan 048 diagnostics: local, debug builds only, logged on release.
                            syncTrace =
                                if (BuildConfig.DEBUG) {
                                    // One row per call: logcat truncates long messages.
                                    SyncTrace(
                                        sink = { dump ->
                                            dump.lineSequence().forEach {
                                                Log.d(SYNC_TRACE_TAG, it)
                                            }
                                        },
                                    )
                                } else {
                                    null
                                },
                        )
                    @Suppress("DEPRECATION") // Media3 AudioSink buffer tuning
                    val sink =
                        DefaultAudioSink.Builder(context)
                            .setEnableFloatOutput(enableFloatOutput)
                            .setEnableAudioTrackPlaybackParams(enableAudioTrackPlaybackParams)
                            .setAudioTrackBufferSizeProvider(
                                DefaultAudioTrackBufferSizeProvider.Builder()
                                    .setMinPcmBufferDurationUs(500_000)
                                    .setMaxPcmBufferDurationUs(1_500_000)
                                    .build(),
                            )
                            .setAudioProcessors(arrayOf(processor))
                            .build()
                    return MusicRemovalAudioSink(sink, processor)
                }
            }
        renderersFactory.setEnableDecoderFallback(true)
        return renderersFactory
    }

    fun createHttpDataSourceFactory(
        transportContext: StreamTransportContext = StreamTransportContext(),
    ): OkHttpMediaDataSource.Factory {
        return OkHttpMediaDataSource.Factory(transportContext = transportContext)
    }

    fun createMediaDataSourceFactory(
        context: Context,
        transportContext: StreamTransportContext = StreamTransportContext(),
    ): DefaultDataSource.Factory {
        return DefaultDataSource.Factory(context, createHttpDataSourceFactory(transportContext))
    }

    private var mediaCache: SimpleCache? = null

    @Synchronized
    fun getMediaCache(context: Context): SimpleCache {
        mediaCache?.let {
            return it
        }
        val appContext = context.applicationContext ?: context
        val cacheDir = File(appContext.cacheDir, "media_cache")
        val evictor = LeastRecentlyUsedCacheEvictor(MAX_DISK_CACHE_BYTES)
        val databaseProvider = StandaloneDatabaseProvider(appContext)
        return SimpleCache(cacheDir, evictor, databaseProvider).also {
            mediaCache = it
        }
    }

    fun getCachingDataSourceFactory(
        context: Context,
        transportContext: StreamTransportContext,
    ): DataSource.Factory =
        getCachingDataSourceFactory(
            context,
            createMediaDataSourceFactory(context, transportContext),
            videoId = transportContext.videoId,
        )

    fun getCachingDataSourceFactory(
        context: Context,
        upstreamFactory: DataSource.Factory = createMediaDataSourceFactory(context),
        videoId: String? = null,
    ): DataSource.Factory {
        return runCatching {
                CacheDataSource.Factory()
                    .setCache(getMediaCache(context))
                    .setCacheKeyFactory(MediaCacheKeyFactory(videoId))
                    .setUpstreamDataSourceFactory(upstreamFactory)
                    .setFlags(CacheDataSource.FLAG_IGNORE_CACHE_ON_ERROR)
            }
            .getOrDefault(upstreamFactory)
    }

    /** Create a basic player, that is used for all types of playback situations inside the app */
    fun createPlayer(
        context: Context,
        trackSelector: DefaultTrackSelector,
        playbackSession: PlaybackSession = PlaybackSession.instance,
        sessionTokenProvider: () -> Long,
        isOffline: Boolean = false,
    ): ExoPlayer {
        val dataSourceFactory = getCachingDataSourceFactory(context)
        val audioAttributes =
            AudioAttributes.Builder()
                .setUsage(C.USAGE_MEDIA)
                .setContentType(C.AUDIO_CONTENT_TYPE_MOVIE)
                .build()

        return ExoPlayer.Builder(context)
            .setUsePlatformDiagnostics(false)
            .setRenderersFactory(
                createRendererFactory(context, playbackSession, sessionTokenProvider),
            )
            .setMediaSourceFactory(DefaultMediaSourceFactory(dataSourceFactory))
            .setTrackSelector(trackSelector)
            .setHandleAudioBecomingNoisy(true)
            .setLoadControl(getLoadControl(isOffline = isOffline))
            .setAudioAttributes(audioAttributes, true)
            .build()
            .apply {
                loadPlaybackParams(playbackSession)
            }
    }

    /**
     * Get the load controls for the player (buffering, etc).
     *
     * The heap target only caps the buffer beyond [MINIMUM_BUFFER_DURATION]: the back buffer counts
     * toward it, so a high-bitrate video could otherwise fill it and never load again.
     *
     * @param isOffline local files are read again at once, so played media isn't kept
     */
    fun getLoadControl(
        bufferingGoalMs: Int = AppSettings.BufferingGoal.value * MILLIS_PER_SECOND,
        isOffline: Boolean = false,
    ): DefaultLoadControl {
        val cappedMaxBufferMs =
            bufferingGoalMs.coerceIn(
                MINIMUM_BUFFER_DURATION,
                MAX_BUFFER_DURATION_MS,
            )
        return DefaultLoadControl.Builder()
            .setAllocator(DefaultAllocator(true, C.DEFAULT_BUFFER_SEGMENT_SIZE))
            .setBackBuffer(if (isOffline) 0 else MAX_BACK_BUFFER_DURATION_MS, false)
            .setBufferDurationsMs(
                MINIMUM_BUFFER_DURATION,
                cappedMaxBufferMs,
                DefaultLoadControl.DEFAULT_BUFFER_FOR_PLAYBACK_MS,
                DefaultLoadControl.DEFAULT_BUFFER_FOR_PLAYBACK_AFTER_REBUFFER_MS,
            )
            .setTargetBufferBytes(TARGET_BUFFER_BYTES)
            .setPrioritizeTimeOverSizeThresholds(true)
            .build()
    }

    /** Load playback parameters such as speed and skip silence */
    fun ExoPlayer.loadPlaybackParams(
        playbackSession: PlaybackSession = PlaybackSession.instance,
    ): ExoPlayer {
        skipSilenceEnabled = PlayerHelper.skipSilence
        playbackParameters = PlaybackParameters(playbackSession.state.value.effectiveSpeed, 1.0f)
        return this
    }
}
