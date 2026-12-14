package com.github.libretube.player

import androidx.annotation.OptIn
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.cache.CacheKeyFactory
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull

/**
 * Normalizes `googlevideo.com/videoplayback` cache keys to `yt:<videoId>:<itag>[:<lmt>]` so cached
 * segments survive signed URL refreshes and mid-stream 403/410 recovery.
 */
@OptIn(UnstableApi::class)
class MediaCacheKeyFactory(
    private val videoId: String? = null,
) : CacheKeyFactory {
    override fun buildCacheKey(dataSpec: DataSpec): String {
        val explicitKey = dataSpec.key
        if (explicitKey != null) return explicitKey
        return normalizeKey(dataSpec.uri.toString(), videoId)
    }

    companion object {
        internal fun normalizeKey(uriString: String, videoId: String?): String {
            val url = uriString.toHttpUrlOrNull()
            val isVideoPlayback =
                url != null &&
                    url.host.endsWith("googlevideo.com") &&
                    url.encodedPath.contains("/videoplayback")
            val itag =
                if (isVideoPlayback) url.queryParameter("itag")?.takeIf { it.isNotBlank() }
                else null
            val resolvedId =
                if (isVideoPlayback) {
                    videoId?.takeIf { it.isNotBlank() }
                        ?: url.queryParameter("id")?.takeIf { it.isNotBlank() }
                } else {
                    null
                }
            return if (resolvedId != null && itag != null) {
                val lmt = url?.queryParameter("lmt")?.takeIf { it.isNotBlank() }
                if (lmt != null) "yt:$resolvedId:$itag:$lmt" else "yt:$resolvedId:$itag"
            } else {
                uriString
            }
        }
    }
}
