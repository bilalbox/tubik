package com.github.libretube.api.poToken

import com.github.libretube.youtube.YouTubeRuntime
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.schabi.newpipe.extractor.NewPipe
import org.schabi.newpipe.extractor.services.youtube.InnertubeClientRequestInfo
import org.schabi.newpipe.extractor.services.youtube.PoTokenProvider
import org.schabi.newpipe.extractor.services.youtube.PoTokenResult
import org.schabi.newpipe.extractor.services.youtube.YoutubeParsingHelper

class PoTokenGenerator(
    private var supportsWebViewProvider: () -> Boolean = {
        YouTubeRuntime.supportsWebViewProvider()
    },
    private var visitorDataProvider: suspend () -> String = {
        val innertubeClientRequestInfo = InnertubeClientRequestInfo.ofWebClient()
        innertubeClientRequestInfo.clientInfo.clientVersion =
            YoutubeParsingHelper.getClientVersion()

        YoutubeParsingHelper.getVisitorDataFromInnertube(
            innertubeClientRequestInfo,
            NewPipe.getPreferredLocalization(),
            NewPipe.getPreferredContentCountry(),
            YoutubeParsingHelper.getYouTubeHeaders(),
            YoutubeParsingHelper.YOUTUBEI_V1_URL,
            null,
            false,
        )
    },
    private var sessionFactory: suspend () -> WebPoTokenSession = {
        YouTubeRuntime.poTokenSessionFactory()
    },
    private var generationTimeoutMs: Long = DEFAULT_GENERATION_TIMEOUT_MS,
) : PoTokenProvider {
    private val tag = PoTokenGenerator::class.simpleName.orEmpty()

    private object WebPoTokenGenLock

    private var webPoTokenVisitorData: String? = null
    private var webPoTokenGenerator: WebPoTokenSession? = null

    @Volatile private var poToken: PoTokenResult? = null

    fun getCachedWebClientPoToken(): PoTokenResult? =
        synchronized(WebPoTokenGenLock) {
            val generator = webPoTokenGenerator
            if (generator == null || generator.isExpired()) {
                generator?.let { closeSessionSafely(it) }
                webPoTokenGenerator = null
                webPoTokenVisitorData = null
                poToken = null
                null
            } else {
                poToken
            }
        }

    override fun getWebClientPoToken(videoId: String): PoTokenResult? {
        if (!supportsWebViewProvider()) {
            return null
        }

        return synchronized(WebPoTokenGenLock) {
            getWebClientPoTokenLocked(videoId, forceRecreate = false)
        }
    }

    private fun closeSessionSafely(session: WebPoTokenSession) {
        YouTubeRuntime.poTokenSessionCloser(session)
    }

    // Bounded blocking bridge required by NewPipe's synchronous PoTokenProvider interface.
    @Suppress("InjectDispatcher", "TooGenericExceptionCaught")
    private fun <T> runBounded(block: suspend () -> T): T = runBlocking {
        val deferred =
            CoroutineScope(Dispatchers.IO).async {
                block()
            }
        try {
            withTimeout(generationTimeoutMs) {
                deferred.await()
            }
        } catch (throwable: Throwable) {
            deferred.cancel()
            throw throwable
        }
    }

    /**
     * @param forceRecreate whether to force the recreation of [webPoTokenGenerator], to be used in
     *   case the current [webPoTokenGenerator] threw an error last time
     *   [PoTokenGenerator.getWebClientPoToken] was called
     */
    @Suppress("LongMethod", "CyclomaticComplexMethod", "ReturnCount", "TooGenericExceptionCaught")
    private fun getWebClientPoTokenLocked(videoId: String, forceRecreate: Boolean): PoTokenResult? {
        val existingGenerator = webPoTokenGenerator
        val shouldRecreate =
            existingGenerator == null ||
                forceRecreate ||
                existingGenerator.isExpired() ||
                webPoTokenVisitorData == null ||
                poToken == null

        if (!shouldRecreate) {
            poToken?.let {
                return it
            }
        }

        var candidateSession: WebPoTokenSession? = existingGenerator
        try {
            if (shouldRecreate) {
                existingGenerator?.let { closeSessionSafely(it) }
                webPoTokenGenerator = null
                webPoTokenVisitorData = null
                poToken = null
                candidateSession = null

                runBounded {
                    val fetchedVisitorData = visitorDataProvider()
                    val createdSession = sessionFactory()
                    candidateSession = createdSession
                    webPoTokenVisitorData = fetchedVisitorData
                    webPoTokenGenerator = createdSession
                }
            }

            val poTokenGenerator = checkNotNull(webPoTokenGenerator) { "Missing PoToken session" }
            val visitorData = checkNotNull(webPoTokenVisitorData) { "Missing visitorData" }

            val generatedToken = runBounded {
                poTokenGenerator.generatePoToken(visitorData)
            }

            if (YouTubeRuntime.isDebugLoggingEnabled()) {
                val _ = runCatching {
                    YouTubeRuntime.logger.d(
                        tag,
                        "poToken for $videoId: $generatedToken, visitor_data=$visitorData",
                    )
                }
            }

            return PoTokenResult(visitorData, generatedToken, generatedToken).also {
                poToken = it
            }
        } catch (throwable: Throwable) {
            candidateSession?.let { closeSessionSafely(it) }
            webPoTokenGenerator?.let {
                if (it !== candidateSession) {
                    closeSessionSafely(it)
                }
            }
            webPoTokenGenerator = null
            webPoTokenVisitorData = null
            poToken = null

            return if (!forceRecreate) {
                val _ = runCatching {
                    YouTubeRuntime.logger.e(tag, "Failed to obtain poToken, retrying", throwable)
                }
                getWebClientPoTokenLocked(videoId = videoId, forceRecreate = true)
            } else {
                val _ = runCatching {
                    YouTubeRuntime.logger.e(
                        tag,
                        "Failed to obtain poToken after recreation",
                        throwable,
                    )
                }
                null
            }
        }
    }

    companion object {
        const val DEFAULT_GENERATION_TIMEOUT_MS = 10_000L
        val instance: PoTokenGenerator = PoTokenGenerator()
    }

    fun configureForTesting(
        supportsWebView: () -> Boolean = { true },
        visitorData: suspend () -> String,
        session: suspend () -> WebPoTokenSession,
        timeoutMs: Long = DEFAULT_GENERATION_TIMEOUT_MS,
    ) {
        synchronized(WebPoTokenGenLock) {
            val _ = runCatching { webPoTokenGenerator?.close() }
            webPoTokenGenerator = null
            webPoTokenVisitorData = null
            poToken = null
            supportsWebViewProvider = supportsWebView
            visitorDataProvider = visitorData
            sessionFactory = session
            generationTimeoutMs = timeoutMs
        }
    }
}
