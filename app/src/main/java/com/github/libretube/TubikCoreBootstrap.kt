package com.github.libretube

import android.content.Context
import android.os.Handler
import android.os.Looper
import android.util.Log
import android.webkit.CookieManager
import androidx.annotation.OptIn
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.upstream.DefaultBandwidthMeter
import com.github.libretube.api.AllowlistMediaServiceRepository
import com.github.libretube.api.HttpLoggingConfigurator
import com.github.libretube.api.MediaServiceRepository
import com.github.libretube.api.PlaylistsHelper
import com.github.libretube.api.poToken.PoTokenWebView
import com.github.libretube.api.poToken.WebPoTokenSession
import com.github.libretube.db.DatabaseHolder
import com.github.libretube.domain.DomainRuntime
import com.github.libretube.domain.settings.AppSettings
import com.github.libretube.helpers.DisplayHelper
import com.github.libretube.helpers.PlayerHelper
import com.github.libretube.helpers.PreferenceHelper
import com.github.libretube.helpers.value
import com.github.libretube.security.NativeTransportBridge
import com.github.libretube.youtube.SabrPlatformCapabilities
import com.github.libretube.youtube.TransportParametersProvider
import com.github.libretube.youtube.YouTubeLogger
import com.github.libretube.youtube.YouTubeRuntime

/**
 * Wires `:core-youtube` and `:core-domain` runtime hooks to Android platform implementations in
 * `:app`, ensuring Allowlist enforcement and native transport integrity remain active on Android.
 */
object TubikCoreBootstrap {
    @OptIn(UnstableApi::class)
    fun initialize(context: Context) {
        val appContext = context.applicationContext ?: context

        YouTubeRuntime.logger = AndroidYouTubeLogger
        YouTubeRuntime.transportParameters = NativeTransportParameters
        YouTubeRuntime.sabrCapabilities = AndroidSabrCapabilities(appContext)
        YouTubeRuntime.localRydEnabled = { AppSettings.LocalDislikes.value }
        YouTubeRuntime.httpLoggingConfigurator = { builder, verbose ->
            HttpLoggingConfigurator.configure(builder, verbose)
        }
        YouTubeRuntime.isDebugLoggingEnabled = { BuildConfig.DEBUG }
        YouTubeRuntime.supportsWebViewProvider = {
            runCatching { CookieManager.getInstance() != null }.getOrDefault(false)
        }
        YouTubeRuntime.poTokenSessionFactory = { PoTokenWebView.newPoTokenGenerator(appContext) }
        YouTubeRuntime.poTokenSessionCloser = ::closePoTokenSessionOnMainThread

        DomainRuntime.databaseProvider = { DatabaseHolder.Database }
        DomainRuntime.settingsProvider = { PreferenceHelper.settingsStore }
        DomainRuntime.authSettingsProvider = { PreferenceHelper.authStore }
        DomainRuntime.isWatchHistoryEnabled = { AppSettings.WatchHistory.value }
        DomainRuntime.repeatModeReader = { PlayerHelper.repeatMode }
        DomainRuntime.repeatModeWriter = { PlayerHelper.repeatMode = it }
        DomainRuntime.playlistFetcher = { id, type -> PlaylistsHelper.getPlaylist(id, type) }
        DomainRuntime.playlistTypeResolver = { id -> PlaylistsHelper.getPlaylistType(id) }

        MediaServiceRepository.instanceProvider = { AllowlistMediaServiceRepository() }
    }

    private fun closePoTokenSessionOnMainThread(session: WebPoTokenSession) {
        val posted = runCatching {
            val mainLooper = Looper.getMainLooper()
            if (mainLooper != null && Looper.myLooper() != mainLooper) {
                Handler(mainLooper).post {
                    runCatching { session.close() }
                }
                true
            } else {
                false
            }
        }
            .getOrDefault(false)
        if (!posted) {
            runCatching { session.close() }
        }
    }

    private object AndroidYouTubeLogger : YouTubeLogger {
        override fun v(tag: String, message: String) {
            Log.v(tag, message)
        }

        override fun d(tag: String, message: String) {
            Log.d(tag, message)
        }

        override fun i(tag: String, message: String) {
            Log.i(tag, message)
        }

        override fun w(tag: String, message: String, throwable: Throwable?) {
            if (throwable != null) Log.w(tag, message, throwable) else Log.w(tag, message)
        }

        override fun e(tag: String, message: String, throwable: Throwable?) {
            if (throwable != null) Log.e(tag, message, throwable) else Log.e(tag, message)
        }
    }

    private object NativeTransportParameters : TransportParametersProvider {
        override val isIntegrityVerified: Boolean
            get() = NativeTransportBridge.isIntegrityVerified

        override val integrityFailureMessage: String
            get() = NativeTransportBridge.INTEGRITY_FAILURE_MESSAGE

        override fun playerPathToken(): String = NativeTransportBridge.playerPathToken()

        override fun visitorIdEndpoint(): String = NativeTransportBridge.visitorIdEndpoint()

        override fun streamingDataKey(): String = NativeTransportBridge.streamingDataKey()

        override fun playabilityStatusKey(): String = NativeTransportBridge.playabilityStatusKey()

        override fun umpPartMask(): Int = NativeTransportBridge.umpPartMask()
    }

    @OptIn(UnstableApi::class)
    private class AndroidSabrCapabilities(private val appContext: Context) :
        SabrPlatformCapabilities {
        private val bandwidthEstimator by lazy {
            DefaultBandwidthMeter.getSingletonInstance(appContext)
        }

        override fun supportsHdr(): Boolean = runCatching {
            DisplayHelper.supportsHdr(appContext)
        }
            .getOrDefault(false)

        override fun bitrateEstimate(): Long = runCatching {
            bandwidthEstimator.bitrateEstimate
        }
            .getOrDefault(DEFAULT_BITRATE_ESTIMATE)
    }

    private const val DEFAULT_BITRATE_ESTIMATE = 1_000_000L
}
