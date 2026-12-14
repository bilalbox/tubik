package com.github.libretube.player

import com.github.libretube.api.poToken.PoTokenGenerator
import java.util.concurrent.TimeUnit
import okhttp3.ConnectionPool
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import org.schabi.newpipe.extractor.services.youtube.PoTokenProvider

/**
 * Video-scoped HTTP/SABR transport context propagated from extraction through stream refresh
 * recovery into playback and download data sources.
 */
data class StreamTransportContext(
    val videoId: String? = null,
    val userAgent: String? = null,
    val headers: Map<String, String> = emptyMap(),
    val httpClient: OkHttpClient = defaultHttpClient,
    val poTokenProvider: PoTokenProvider = PoTokenGenerator.instance,
) {
    fun resolveUserAgent(url: String? = null): String {
        val headerUserAgent =
            headers.entries
                .firstOrNull { it.key.equals("User-Agent", ignoreCase = true) }
                ?.value
                ?.takeIf { it.isNotBlank() }

        return resolveUrlClientUserAgent(url)
            ?: userAgent?.takeIf { it.isNotBlank() }
            ?: headerUserAgent
            ?: DEFAULT_USER_AGENT
    }

    companion object {
        const val DEFAULT_USER_AGENT =
            "Mozilla/5.0 (Windows NT 10.0; Win64; x64; rv:135.0) Gecko/20100101 Firefox/135.0"
        const val IOS_USER_AGENT =
            "com.google.ios.youtube/21.03.2(iPhone16,2; U; CPU iOS 18_7_2 like Mac OS X; US)"
        const val ANDROID_KIDS_USER_AGENT =
            "com.google.android.apps.youtube.kids/9.44.2 (Linux; U; Android 15; US) gzip"
        const val ANDROID_VR_USER_AGENT =
            "com.google.android.apps.youtube.vr.oculus/1.61.48 " +
                "(Linux; U; Android 12L; eureka-user Build/SQ3A.220605.009.A1) gzip"
        const val VISIONOS_USER_AGENT =
            "com.google.visionos.youtube/1.02(RealityDevice14,1; U; CPU visionOS 25_6_0 like Mac OS X; GB)"

        private const val POOL_MAX_IDLE_CONNECTIONS = 10
        private const val POOL_KEEP_ALIVE_MINUTES = 5L
        private const val CONNECT_TIMEOUT_SECONDS = 15L
        private const val READ_TIMEOUT_SECONDS = 20L

        val sharedConnectionPool =
            ConnectionPool(POOL_MAX_IDLE_CONNECTIONS, POOL_KEEP_ALIVE_MINUTES, TimeUnit.MINUTES)

        val defaultHttpClient: OkHttpClient =
            OkHttpClient.Builder()
                .connectionPool(sharedConnectionPool)
                .connectTimeout(CONNECT_TIMEOUT_SECONDS, TimeUnit.SECONDS)
                .readTimeout(READ_TIMEOUT_SECONDS, TimeUnit.SECONDS)
                .build()

        fun userAgentForClientName(clientName: String?): String? =
            when (clientName?.uppercase()) {
                "IOS" -> IOS_USER_AGENT
                "ANDROID_KIDS" -> ANDROID_KIDS_USER_AGENT
                "ANDROID_VR" -> ANDROID_VR_USER_AGENT
                "WEB",
                "MWEB",
                "TVHTML5",
                "WEB_REMIX",
                "WEB_EMBEDDED_PLAYER",
                "WEB_CREATOR" -> DEFAULT_USER_AGENT
                "VISIONOS" -> VISIONOS_USER_AGENT
                else -> null
            }

        internal fun resolveUrlClientUserAgent(url: String?): String? {
            if (url.isNullOrBlank()) return null
            val clientName =
                url.toHttpUrlOrNull()?.queryParameter("c") ?: extractRawQueryParam(url, "c")
            return userAgentForClientName(clientName)
        }

        private fun extractRawQueryParam(url: String, paramName: String): String? {
            val queryStart = url.indexOf('?')
            return if (queryStart < 0 || queryStart + 1 >= url.length) {
                null
            } else {
                val query = url.substring(queryStart + 1).substringBefore('#')
                query.split('&').firstNotNullOfOrNull { pair ->
                    val eqIdx = pair.indexOf('=')
                    if (eqIdx > 0 && pair.substring(0, eqIdx) == paramName) {
                        pair.substring(eqIdx + 1)
                    } else {
                        null
                    }
                }
            }
        }
    }
}
