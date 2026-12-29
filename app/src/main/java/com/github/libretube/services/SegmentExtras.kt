package com.github.libretube.services

import android.os.Bundle
import com.github.libretube.api.JsonHelper
import com.github.libretube.constants.IntentData
import com.github.libretube.domain.SegmentSource
import kotlinx.serialization.encodeToString

/** The segments of the video, for the player UI. */
internal suspend fun segmentExtras(videoId: String, isDownload: Boolean): Bundle {
    val segments = SegmentSource().load(videoId, isDownload)
    return Bundle().apply {
        putString(IntentData.videoId, videoId)
        // JSON-encoded as work-around for https://github.com/androidx/media/issues/564
        putString(IntentData.segments, JsonHelper.json.encodeToString(segments))
    }
}
