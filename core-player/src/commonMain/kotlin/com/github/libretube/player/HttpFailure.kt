package com.github.libretube.player

/**
 * Platform-neutral HTTP status failure for stream recovery (403/410). Android maps Media3
 * `HttpDataSource.InvalidResponseCodeException` to this before calling [PlaybackStreamResolver].
 */
class HttpFailure(
    val code: Int,
    message: String? = null,
    cause: Throwable? = null,
) : Exception(message ?: "HTTP $code", cause)
