package com.github.libretube.youtube

import com.github.libretube.api.poToken.WebPoTokenSession
import okhttp3.OkHttpClient

/** Platform-agnostic logger used by `:core-youtube` and `:core-domain`. */
interface YouTubeLogger {
    fun v(tag: String, message: String) {}

    fun d(tag: String, message: String) {}

    fun i(tag: String, message: String) {}

    fun w(tag: String, message: String, throwable: Throwable? = null) {}

    fun e(tag: String, message: String, throwable: Throwable? = null) {}
}

/** Default no-op logger for plain JVM hosts and unit tests. */
object NoOpYouTubeLogger : YouTubeLogger

/** Provides transport endpoints, JSON keys, and UMP mask for YouTube fallback and SABR. */
interface TransportParametersProvider {
    val isIntegrityVerified: Boolean
    val integrityFailureMessage: String

    fun playerPathToken(): String

    fun visitorIdEndpoint(): String

    fun streamingDataKey(): String

    fun playabilityStatusKey(): String

    fun umpPartMask(): Int
}

/** Default transport parameters for plain JVM hosts and unit tests. */
object DefaultTransportParametersProvider : TransportParametersProvider {
    override val isIntegrityVerified: Boolean = true
    override val integrityFailureMessage: String =
        "Unofficial build: the APK signature does not match, so some videos cannot be played."

    override fun playerPathToken(): String = "/youtubei/v1/player"

    override fun visitorIdEndpoint(): String =
        "https://www.youtube.com/youtubei/v1/visitor_id?prettyPrint=false"

    override fun streamingDataKey(): String = "streamingData"

    override fun playabilityStatusKey(): String = "playabilityStatus"

    override fun umpPartMask(): Int = 0
}

/** Platform capabilities used by SABR requests (HDR support and bandwidth estimation). */
interface SabrPlatformCapabilities {
    fun supportsHdr(): Boolean

    fun bitrateEstimate(): Long
}

/** Default SABR capabilities for plain JVM hosts and unit tests. */
object DefaultSabrPlatformCapabilities : SabrPlatformCapabilities {
    private const val DEFAULT_BITRATE_ESTIMATE = 1_000_000L

    override fun supportsHdr(): Boolean = false

    override fun bitrateEstimate(): Long = DEFAULT_BITRATE_ESTIMATE
}

/**
 * Runtime hooks configured by the host application (`:app` on Android, or test/desktop hosts on
 * JVM) to supply platform-specific implementations without leaking Android/Media3 into KMP cores.
 */
object YouTubeRuntime {
    @Volatile var logger: YouTubeLogger = NoOpYouTubeLogger

    @Volatile
    var transportParameters: TransportParametersProvider = DefaultTransportParametersProvider

    @Volatile var sabrCapabilities: SabrPlatformCapabilities = DefaultSabrPlatformCapabilities

    @Volatile var localRydEnabled: () -> Boolean = { true }

    @Volatile var httpLoggingConfigurator: (OkHttpClient.Builder, Boolean) -> Unit = { _, _ -> }

    @Volatile var isDebugLoggingEnabled: () -> Boolean = { false }

    @Volatile var supportsWebViewProvider: () -> Boolean = { false }

    @Volatile
    var poTokenSessionFactory: suspend () -> WebPoTokenSession = {
        error("YouTubeRuntime.poTokenSessionFactory is not configured")
    }

    @Volatile
    var poTokenSessionCloser: (WebPoTokenSession) -> Unit = { session ->
        val _ = runCatching { session.close() }
    }
}
