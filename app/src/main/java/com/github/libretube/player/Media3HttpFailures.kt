package com.github.libretube.player

import androidx.annotation.OptIn
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.HttpDataSource
import java.util.Collections
import java.util.IdentityHashMap

private const val MaxCauseDepth = 16

/**
 * Maps Media3 HTTP failures into [HttpFailure] so [PlaybackStreamResolver] stays free of Media3.
 */
@OptIn(UnstableApi::class)
@Suppress("ReturnCount") // Early exits while walking the cause chain.
fun Throwable?.asStreamRecoveryError(): Throwable? {
    if (this == null) return null
    val visited = Collections.newSetFromMap(IdentityHashMap<Throwable, Boolean>())
    var current: Throwable? = this
    var depth = 0
    while (current != null && depth < MaxCauseDepth && visited.add(current)) {
        when (current) {
            is HttpDataSource.InvalidResponseCodeException ->
                return HttpFailure(current.responseCode, cause = this)
            is HttpFailure -> return current
            else -> {
                current = current.cause
                depth++
            }
        }
    }
    return this
}
