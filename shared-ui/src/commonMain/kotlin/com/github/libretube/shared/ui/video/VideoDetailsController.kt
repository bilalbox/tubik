package com.github.libretube.shared.ui.video

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.github.libretube.api.obj.StreamItem
import com.github.libretube.api.obj.Streams
import com.github.libretube.extensions.toID
import com.github.libretube.shared.ui.library.attempt
import com.github.libretube.util.AccessControl
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

/** @property label the category of SponsorBlock for the whole video */
data class RelatedVideo(
    val item: StreamItem,
    val positionMillis: Long? = null,
    val label: String? = null,
) {
    val id: String
        get() = item.url.orEmpty().toID()
}

data class VideoDetails(val id: String, val streams: Streams, val isOffline: Boolean = false)

/**
 * @property canComment whether there is a button for comments
 * @property label the category of SponsorBlock for the whole video
 */
data class VideoDetailsState(
    val video: VideoDetails? = null,
    val related: List<RelatedVideo> = emptyList(),
    val canComment: Boolean = false,
    val label: String? = null,
)

interface RelatedSource {
    /** Whether the user wants to see related videos. */
    val isOn: Boolean

    /** Downloaded videos, which are related to each other while there is no internet. */
    suspend fun downloads(): List<StreamItem>

    suspend fun position(videoId: String): Long?

    suspend fun label(videoId: String): String?
}

/** What is shown about the video that is played. */
class VideoDetailsController(
    private val scope: CoroutineScope,
    private val accessControl: AccessControl,
    private val source: RelatedSource,
) {
    var state by mutableStateOf(VideoDetailsState())
        private set

    private var job: Job? = null

    private val canShowRelated
        get() = accessControl.policy.canViewRelatedStreams(source.isOn)

    fun show(video: VideoDetails) {
        job?.cancel()
        // it is shown again when something about it became known
        val isSame = state.video?.id == video.id && canShowRelated
        state =
            VideoDetailsState(
                video,
                related = if (isSame) state.related else emptyList(),
                canComment = accessControl.policy.canViewComments,
                label = state.label,
            )
        loadRelated(video)
    }

    /** While another video is loaded. */
    fun hide() {
        job?.cancel()
        state = state.copy(video = null, related = emptyList())
    }

    fun setLabel(label: String?) {
        state = state.copy(label = label)
    }

    /** Call whenever the screen is shown again: the Allowlist or settings may have changed. */
    fun onShown() {
        val canShow = canShowRelated
        state =
            state.copy(
                canComment = accessControl.policy.canViewComments,
                related = if (canShow) state.related else emptyList(),
            )
        val video = state.video ?: return
        if (!canShow) job?.cancel() else loadRelated(video)
    }

    private fun loadRelated(video: VideoDetails) {
        job?.cancel()
        if (!canShowRelated) return
        job = scope.launch {
            val items =
                if (video.isOffline) attempt { source.downloads() }.orEmpty()
                else video.streams.relatedStreams.filter { !it.title.isNullOrBlank() }
            val known = state.related.associateBy { it.id }
            val videos =
                items
                    .filter { it.url.orEmpty().toID() != video.id }
                    .distinctBy { it.url.orEmpty().toID() }
                    .map { RelatedVideo(it, label = known[it.url.orEmpty().toID()]?.label) }
            publish(videos)
            val positions = videos.associate { it.id to attempt { source.position(it.id) } }
            publish(state.related.map { it.copy(positionMillis = positions[it.id]) })
        }
    }

    /** Only for videos that are visible, as each of them is a request. */
    suspend fun loadLabel(id: String) {
        if (!canShowRelated || state.related.find { it.id == id }?.label != null) return
        val label = attempt { source.label(id) } ?: return
        publish(state.related.map { if (it.id == id) it.copy(label = label) else it })
    }

    // the Allowlist may have been turned on while something was loading
    private fun publish(videos: List<RelatedVideo>) {
        state = state.copy(related = if (canShowRelated) videos else emptyList())
    }
}
