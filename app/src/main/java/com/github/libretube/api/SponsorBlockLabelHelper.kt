package com.github.libretube.api

import android.util.LruCache
import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import androidx.annotation.VisibleForTesting
import com.github.libretube.R
import com.github.libretube.api.obj.VideoLabelData
import com.github.libretube.extensions.sha256Sum
import kotlinx.coroutines.CancellationException

object SponsorBlockLabelHelper {
    /** [data] is null for videos without a label, which are by far the most. */
    private class CachedLabel(val data: VideoLabelData?)

    private val cache = LruCache<String, CachedLabel>(256)

    /**
     * Returns the full video labels for a video.
     *
     * A full-video label is used, when the entire video is connected to the label, such as a
     * sponsored video, or exclusive-access from a company.
     *
     * See https://wiki.sponsor.ajay.app/w/Full_Video_Labels for more details.
     */
    suspend fun getVideoLabels(videoId: String): VideoLabelData? =
        // use hashed video id for privacy
        // https://wiki.sponsor.ajay.app/w/API_Docs/Draft#GET_/api/videoLabels/:sha256HashPrefix
        getVideoLabels(videoId) {
            RetrofitInstance.externalApi.getVideoLabels(it.sha256Sum().substring(0, 5))
        }

    @VisibleForTesting
    internal suspend fun getVideoLabels(
        videoId: String,
        fetch: suspend (String) -> List<VideoLabelData>,
    ): VideoLabelData? {
        cache.get(videoId)?.let {
            return it.data
        }

        // a failed request isn't cached, only the answer that there is no label
        return runCatching {
            fetch(videoId)
                .firstOrNull { it.videoID == videoId }
                .also { cache.put(videoId, CachedLabel(it)) }
        }
            .onFailure { if (it is CancellationException) throw it }
            .getOrNull()
    }

    @VisibleForTesting internal fun clearCache() = cache.evictAll()

    /**
     * Returns a suitable drawable to display the category.
     *
     * If there is no matching icon, `null` is returned.
     */
    @DrawableRes
    fun categoryIcon(category: String?): Int? =
        when (category) {
            "exclusive_access" -> R.drawable.ic_exclusive_content
            "selfpromo" -> R.drawable.ic_selfpromo_content
            "sponsor" -> R.drawable.ic_paid_content
            else -> null
        }

    /**
     * Returns a suitable label to display the category.
     *
     * If there is no matching label, `null` is returned.
     */
    @StringRes
    fun categoryLabel(category: String?): Int? =
        when (category) {
            "sponsor" -> R.string.category_sponsor
            "exclusive_access" -> R.string.category_exclusive_access
            "selfpromo" -> R.string.category_selfpromo
            else -> null
        }
}
