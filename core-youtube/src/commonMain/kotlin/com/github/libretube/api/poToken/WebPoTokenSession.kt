package com.github.libretube.api.poToken

/** Platform session capable of minting Web PoTokens (e.g., WebView + BotGuard on Android). */
interface WebPoTokenSession {
    suspend fun generatePoToken(identifier: String): String

    fun isExpired(): Boolean

    fun close()
}

class PoTokenException(message: String) : Exception(message)
