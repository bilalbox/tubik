package com.github.libretube.util

import androidx.collection.LruCache
import com.github.libretube.player.StreamTransportContext
import com.github.libretube.youtube.YouTubeRuntime
import java.io.IOException
import java.nio.charset.StandardCharsets
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.ConnectionPool
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import okhttp3.RequestBody.Companion.toRequestBody
import org.schabi.newpipe.extractor.downloader.Downloader
import org.schabi.newpipe.extractor.downloader.Request
import org.schabi.newpipe.extractor.downloader.Response
import org.schabi.newpipe.extractor.exceptions.ReCaptchaException

// OkHttp-backed NewPipe Downloader with iOS/Android Kids player fallback logic.
@Suppress("TooManyFunctions", "ReturnCount")
class NewPipeDownloaderImpl(
    private val client: OkHttpClient = httpClient,
    maxUserAgentEntries: Int = DEFAULT_USER_AGENT_CACHE_SIZE,
) : Downloader() {

    private val clientUserAgentsByVideoId = LruCache<String, String>(maxUserAgentEntries)

    @Volatile private var cachedIosVisitorData: String? = null

    fun recordedUserAgent(videoId: String?): String? {
        val key = videoId?.takeIf { it.isNotBlank() } ?: return null
        return synchronized(clientUserAgentsByVideoId) { clientUserAgentsByVideoId[key] }
    }

    internal fun recordUserAgent(videoId: String?, userAgent: String) {
        if (!videoId.isNullOrBlank() && userAgent.isNotBlank()) {
            synchronized(clientUserAgentsByVideoId) {
                clientUserAgentsByVideoId.put(videoId, userAgent)
            }
        }
    }

    @Throws(IOException::class, ReCaptchaException::class)
    override fun execute(request: Request): Response {
        val url = request.url()
        val dataToSend = request.dataToSend()
        val builtRequest = buildOkHttpRequest(request)
        val response = client.newCall(builtRequest).execute()

        if (response.code == HTTP_TOO_MANY_REQUESTS) {
            response.close()
            throw ReCaptchaException("reCaptcha Challenge requested", url)
        }
        return handleOkHttpResponse(url, dataToSend, builtRequest, response)
    }

    private fun handleOkHttpResponse(
        url: String,
        dataToSend: ByteArray?,
        builtRequest: okhttp3.Request,
        response: okhttp3.Response,
    ): Response {
        val responseBodyToReturn = response.body.string()
        val playerPathToken = YouTubeRuntime.transportParameters.playerPathToken()
        val isPlayerRequest =
            dataToSend != null && playerPathToken.isNotEmpty() && url.contains(playerPathToken)
        val videoId = if (isPlayerRequest) extractVideoId(dataToSend) else null
        val isStreamPlayerRequest = isPlayerRequest && !isMetadataOnlyPlayerRequest(url)
        logYoutubeiRequest(
            url,
            response.code,
            dataToSend != null,
            playerPathToken,
            isStreamPlayerRequest,
        )

        val needsFallback =
            isStreamPlayerRequest &&
                (!response.isSuccessful ||
                    shouldRetryPlayerWithFallbackClient(url, dataToSend, responseBodyToReturn))
        if (needsFallback) {
            retryWithLogging(url, dataToSend, videoId, response.code, responseBodyToReturn)?.let {
                return it
            }
        } else if (isStreamPlayerRequest) {
            val primaryUserAgent =
                resolvePrimaryRequestUserAgent(dataToSend, builtRequest.header("User-Agent"))
            recordUserAgent(videoId, primaryUserAgent)
        }
        return Response(
            response.code,
            response.message,
            response.headers.toMultimap(),
            responseBodyToReturn,
            response.request.url.toString(),
        )
    }

    internal fun isMetadataOnlyPlayerRequest(url: String): Boolean {
        val fields = extractQueryParam(url, "\$fields") ?: return false
        if (fields.isBlank()) return false
        val streamingKey = YouTubeRuntime.transportParameters.streamingDataKey()
        val playabilityKey = YouTubeRuntime.transportParameters.playabilityStatusKey()
        val hasStreamingKey =
            streamingKey.isNotEmpty() && fields.contains(streamingKey, ignoreCase = true)
        val hasPlayabilityKey =
            playabilityKey.isNotEmpty() && fields.contains(playabilityKey, ignoreCase = true)
        return !hasStreamingKey && !hasPlayabilityKey
    }

    internal fun shouldRetryPlayerWithFallbackClient(
        url: String,
        dataToSend: ByteArray?,
        responseBody: String,
    ): Boolean {
        val playerPathToken = YouTubeRuntime.transportParameters.playerPathToken()
        val isEligible =
            dataToSend != null && playerPathToken.isNotEmpty() && url.contains(playerPathToken)
        if (!isEligible || isMetadataOnlyPlayerRequest(url)) {
            return false
        }
        return try {
            val json = Json.parseToJsonElement(responseBody).jsonObject
            !hasUsablePlayableStreams(json)
        } catch (_: Exception) {
            false
        }
    }

    internal fun hasUsablePlayableStreams(responseJson: JsonObject): Boolean {
        val status =
            responseJson[YouTubeRuntime.transportParameters.playabilityStatusKey()]
                ?.jsonObject
                ?.get("status")
                ?.jsonPrimitive
                ?.contentOrNull
        if (status == null || !status.equals("OK", ignoreCase = true)) {
            return false
        }

        val streamingData =
            responseJson[YouTubeRuntime.transportParameters.streamingDataKey()]?.jsonObject
                ?: return false
        val hlsUrl = streamingData["hlsManifestUrl"]?.jsonPrimitive?.contentOrNull
        if (!hlsUrl.isNullOrBlank()) return true
        val dashUrl = streamingData["dashManifestUrl"]?.jsonPrimitive?.contentOrNull
        if (!dashUrl.isNullOrBlank()) return true

        fun hasPlayableFormat(arrayKey: String): Boolean {
            val array = streamingData[arrayKey] as? JsonArray ?: return false
            return array.any { element ->
                val obj = element as? JsonObject ?: return@any false
                val directUrl = obj["url"]?.jsonPrimitive?.contentOrNull
                val sigCipher =
                    obj["signatureCipher"]?.jsonPrimitive?.contentOrNull
                        ?: obj["cipher"]?.jsonPrimitive?.contentOrNull
                !directUrl.isNullOrBlank() || !sigCipher.isNullOrBlank()
            }
        }

        return hasPlayableFormat("adaptiveFormats") || hasPlayableFormat("formats")
    }

    private fun extractVideoId(bodyBytes: ByteArray): String? {
        return try {
            val payload =
                Json.parseToJsonElement(String(bodyBytes, StandardCharsets.UTF_8)).jsonObject
            payload["videoId"]?.jsonPrimitive?.contentOrNull
        } catch (_: Exception) {
            null
        }
    }

    private fun resolvePrimaryRequestUserAgent(
        dataToSend: ByteArray,
        headerUserAgent: String?,
    ): String {
        val clientName =
            try {
                val payload =
                    Json.parseToJsonElement(String(dataToSend, StandardCharsets.UTF_8)).jsonObject
                payload["context"]
                    ?.jsonObject
                    ?.get("client")
                    ?.jsonObject
                    ?.get("clientName")
                    ?.jsonPrimitive
                    ?.contentOrNull
            } catch (_: Exception) {
                null
            }
        return userAgentForClientName(clientName) ?: headerUserAgent ?: USER_AGENT
    }

    private fun buildOkHttpRequest(request: Request): okhttp3.Request {
        val dataToSend = request.dataToSend()
        val requestBuilder =
            okhttp3.Request.Builder()
                .method(request.httpMethod(), dataToSend?.toRequestBody())
                .url(request.url())
                .addHeader("User-Agent", USER_AGENT)

        for ((headerKey, headerValues) in request.headers()) {
            requestBuilder.removeHeader(headerKey)
            for (headerValue in headerValues) {
                requestBuilder.addHeader(headerKey, headerValue)
            }
        }
        return requestBuilder.build()
    }

    private fun retryWithLogging(
        url: String,
        dataToSend: ByteArray,
        videoId: String?,
        httpCode: Int,
        primaryBody: String,
    ): Response? {
        logPlayer(
            "primary client unusable for $videoId (http=$httpCode, " +
                "${summarizePlayability(primaryBody)}), trying fallback clients",
        )
        val fallback = retryPlayerWithFallbackClients(url, dataToSend, videoId)
        if (fallback == null) logPlayer("all fallback clients failed for $videoId")
        return fallback
    }

    private fun logYoutubeiRequest(
        url: String,
        httpCode: Int,
        hasBody: Boolean,
        playerPathToken: String,
        isPlayerRequest: Boolean,
    ) {
        if (!url.contains("/youtubei/")) return
        logPlayer(
            "request path=${url.substringBefore('?').substringAfter("://")} http=$httpCode " +
                "hasBody=$hasBody tokenLength=${playerPathToken.length} isPlayer=$isPlayerRequest",
        )
    }

    private fun logPlayer(message: String) {
        val _ = runCatching { YouTubeRuntime.logger.i(LOG_TAG, message) }
    }

    private fun summarizePlayability(body: String): String =
        try {
            val status =
                Json.parseToJsonElement(body)
                    .jsonObject[YouTubeRuntime.transportParameters.playabilityStatusKey()]
                    ?.jsonObject
            "status=${status?.get("status")?.jsonPrimitive?.contentOrNull}, " +
                "reason=${status?.get("reason")?.jsonPrimitive?.contentOrNull}"
        } catch (_: Exception) {
            "unparseable response"
        }

    private fun retryPlayerWithFallbackClients(
        url: String,
        originalBodyBytes: ByteArray,
        videoId: String?,
    ): Response? {
        // Prefer ANDROID_KIDS and ANDROID_VR over untokened IOS: IOS streams often fail with
        // HTTP 403 on mid-stream byte ranges without an iOS PoToken.
        return retryPlayerWithAndroidKidsClient(url, originalBodyBytes, videoId)
            ?: retryPlayerWithAndroidVrClient(url, originalBodyBytes, videoId)
            ?: retryPlayerWithIosClient(url, originalBodyBytes, videoId)
    }

    private fun retryPlayerWithIosClient(
        url: String,
        originalBodyBytes: ByteArray,
        videoId: String?,
    ): Response? {
        return runCatching {
            val payload =
                Json.parseToJsonElement(String(originalBodyBytes, StandardCharsets.UTF_8))
                    .jsonObject
            val clientObj = payload["context"]?.jsonObject?.get("client")?.jsonObject ?: return null
            val hl = clientObj["hl"]?.jsonPrimitive?.contentOrNull ?: "en"
            val gl = clientObj["gl"]?.jsonPrimitive?.contentOrNull ?: "US"

            val visitorData =
                cachedIosVisitorData
                    ?: fetchIosVisitorData(hl, gl)?.also {
                        cachedIosVisitorData = it
                    }

            val updatedPayload = buildIosClientPayload(payload, visitorData) ?: return null
            val fallbackResponse =
                executePlayerFallbackRequest(url, updatedPayload, IOS_USER_AGENT, videoId)
            if (fallbackResponse == null) {
                cachedIosVisitorData = null
            }
            fallbackResponse
        }
            .onFailure {
                logPlayer("iOS fallback threw ${it.javaClass.simpleName}: ${it.message}")
            }
            .getOrNull()
    }

    private fun retryPlayerWithAndroidKidsClient(
        url: String,
        originalBodyBytes: ByteArray,
        videoId: String?,
    ): Response? =
        retryClientPayload(url, originalBodyBytes, videoId, ANDROID_KIDS_USER_AGENT) {
            buildAndroidKidsClientPayload(it)
        }

    private fun retryPlayerWithAndroidVrClient(
        url: String,
        originalBodyBytes: ByteArray,
        videoId: String?,
    ): Response? =
        retryClientPayload(url, originalBodyBytes, videoId, ANDROID_VR_USER_AGENT) {
            buildAndroidVrClientPayload(it)
        }

    private fun retryClientPayload(
        url: String,
        originalBodyBytes: ByteArray,
        videoId: String?,
        userAgent: String,
        buildPayload: (JsonObject) -> JsonObject?,
    ): Response? = runCatching {
        val payload =
            Json.parseToJsonElement(String(originalBodyBytes, StandardCharsets.UTF_8)).jsonObject
        val updatedPayload = buildPayload(payload) ?: return null
        executePlayerFallbackRequest(url, updatedPayload, userAgent, videoId)
    }
        .onFailure {
            val label = userAgent.substringBefore('/')
            logPlayer("$label fallback threw ${it.javaClass.simpleName}: ${it.message}")
        }
        .getOrNull()

    internal fun buildIosClientPayload(payload: JsonObject, visitorData: String?): JsonObject? =
        YoutubeiFallbackPayloads.buildIosClientPayload(payload, visitorData)

    internal fun buildAndroidKidsClientPayload(payload: JsonObject): JsonObject? =
        YoutubeiFallbackPayloads.buildAndroidKidsClientPayload(payload)

    internal fun buildAndroidVrClientPayload(payload: JsonObject): JsonObject? =
        YoutubeiFallbackPayloads.buildAndroidVrClientPayload(payload)

    private fun executePlayerFallbackRequest(
        url: String,
        payload: JsonObject,
        userAgent: String,
        videoId: String?,
    ): Response? {
        val newBodyBytes = payload.toString().toByteArray(StandardCharsets.UTF_8)
        val req =
            okhttp3.Request.Builder()
                .post(newBodyBytes.toRequestBody())
                .url(url)
                .addHeader("Content-Type", "application/json")
                .addHeader("User-Agent", userAgent)
                .addHeader("X-Goog-Api-Format-Version", "2")
                .build()

        return client.newCall(req).execute().use { resp ->
            if (!resp.isSuccessful) {
                logPlayer(
                    "fallback ${userAgent.substringBefore('/')} http=${resp.code} for $videoId",
                )
                return null
            }
            val bodyStr = resp.body.string()
            val json = Json.parseToJsonElement(bodyStr).jsonObject
            val usable = hasUsablePlayableStreams(json)
            logPlayer(
                "fallback ${userAgent.substringBefore('/')} for $videoId: usable=$usable, " +
                    summarizePlayability(bodyStr),
            )
            if (usable) {
                val resolvedVideoId = videoId ?: payload["videoId"]?.jsonPrimitive?.contentOrNull
                recordUserAgent(resolvedVideoId, userAgent)
                Response(
                    resp.code,
                    resp.message,
                    resp.headers.toMultimap(),
                    bodyStr,
                    resp.request.url.toString(),
                )
            } else {
                null
            }
        }
    }

    private fun fetchIosVisitorData(hl: String, gl: String): String? {
        return try {
            val root = buildJsonObject {
                put(
                    "context",
                    buildJsonObject {
                        put(
                            "client",
                            buildJsonObject {
                                put("clientName", JsonPrimitive(IOS_CLIENT_NAME))
                                put("clientVersion", JsonPrimitive(IOS_CLIENT_VERSION))
                                put("deviceMake", JsonPrimitive("Apple"))
                                put("deviceModel", JsonPrimitive(IOS_DEVICE_MODEL))
                                put("osName", JsonPrimitive("iOS"))
                                put("osVersion", JsonPrimitive(IOS_OS_VERSION))
                                put("hl", JsonPrimitive(hl))
                                put("gl", JsonPrimitive(gl))
                            },
                        )
                    },
                )
            }
            val bodyBytes = root.toString().toByteArray(StandardCharsets.UTF_8)
            val req =
                okhttp3.Request.Builder()
                    .post(bodyBytes.toRequestBody())
                    .url(YouTubeRuntime.transportParameters.visitorIdEndpoint())
                    .addHeader("Content-Type", "application/json")
                    .addHeader("User-Agent", IOS_USER_AGENT)
                    .addHeader("X-Goog-Api-Format-Version", "2")
                    .build()
            client.newCall(req).execute().use { resp ->
                val json = Json.parseToJsonElement(resp.body.string()).jsonObject
                json["responseContext"]
                    ?.jsonObject
                    ?.get("visitorData")
                    ?.jsonPrimitive
                    ?.contentOrNull
            }
        } catch (_: Exception) {
            null
        }
    }

    companion object {
        private const val LOG_TAG = "TubikPlayer"
        private const val HTTP_TOO_MANY_REQUESTS = 429
        const val DEFAULT_USER_AGENT_CACHE_SIZE = 128

        const val USER_AGENT = StreamTransportContext.DEFAULT_USER_AGENT

        internal const val IOS_CLIENT_NAME = "IOS"
        internal const val IOS_CLIENT_VERSION = "21.03.2"
        internal const val IOS_DEVICE_MODEL = "iPhone16,2"
        internal const val IOS_OS_VERSION = "18.7.2.22H124"
        const val IOS_USER_AGENT = StreamTransportContext.IOS_USER_AGENT

        internal const val ANDROID_KIDS_CLIENT_NAME = "ANDROID_KIDS"
        internal const val ANDROID_KIDS_CLIENT_VERSION = "9.44.2"
        const val ANDROID_KIDS_USER_AGENT = StreamTransportContext.ANDROID_KIDS_USER_AGENT

        internal const val ANDROID_VR_CLIENT_NAME = "ANDROID_VR"
        internal const val ANDROID_VR_CLIENT_VERSION = "1.61.48"
        const val ANDROID_VR_USER_AGENT = StreamTransportContext.ANDROID_VR_USER_AGENT

        const val VISIONOS_USER_AGENT = StreamTransportContext.VISIONOS_USER_AGENT

        val sharedConnectionPool: ConnectionPool = StreamTransportContext.sharedConnectionPool

        val httpClient: OkHttpClient = StreamTransportContext.defaultHttpClient

        fun userAgentForClientName(clientName: String?): String? =
            StreamTransportContext.userAgentForClientName(clientName)

        internal fun extractQueryParam(url: String, paramName: String): String? {
            val parsedUrl = url.toHttpUrlOrNull()
            return parsedUrl?.queryParameter(paramName) ?: extractRawQueryParam(url, paramName)
        }

        private fun extractRawQueryParam(url: String, paramName: String): String? {
            val queryStart = url.indexOf('?')
            if (queryStart < 0 || queryStart + 1 >= url.length) return null
            val query = url.substring(queryStart + 1).substringBefore('#')
            return query.split('&').firstNotNullOfOrNull { pair ->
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
