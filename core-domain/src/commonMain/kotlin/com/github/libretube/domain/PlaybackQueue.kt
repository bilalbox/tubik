package com.github.libretube.domain

import com.github.libretube.api.MediaServiceRepository
import com.github.libretube.api.obj.StreamItem
import com.github.libretube.constants.PreferenceKeys
import com.github.libretube.data.settings.SettingsStore
import com.github.libretube.domain.settings.AppSettings
import com.github.libretube.enums.PlaylistType
import com.github.libretube.extensions.toID
import com.github.libretube.util.AccessControl
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancelChildren
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.getAndUpdate
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/** What the player does when a video has ended. */
sealed interface AfterVideo {
    data object Stop : AfterVideo

    /** The same video from its start. */
    data object Replay : AfterVideo

    data class Play(val videoId: String) : AfterVideo

    /** The video of [PlaybackQueue.countdown] is played once the countdown is over. */
    data object CountDown : AfterVideo
}

/**
 * The Queue, and the rules of what plays next. The player tells what happens and does what it is
 * told; it doesn't choose videos.
 *
 * @param canPlayRelated given whether related videos are turned on in the settings
 */
@Suppress("TooManyFunctions") // one per thing that can happen to the queue
class PlaybackQueue(
    private val settings: () -> SettingsStore = DomainRuntime::settings,
    private val canPlayRelated: (Boolean) -> Boolean = {
        AccessControl.instance.policy.canViewRelatedStreams(it)
    },
    private val loader: QueueLoader = RepositoryQueueLoader,
    scope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.IO),
) {
    /** Ends with the queue that is loaded. */
    private val loading =
        CoroutineScope(scope.coroutineContext + SupervisorJob(scope.coroutineContext[Job]))
    private val source = MutableStateFlow<QueueSource?>(null)
    private val mutableContents = MutableStateFlow(QueueContents())
    private val mutableCountdown = MutableStateFlow<String?>(null)

    val contents: StateFlow<QueueContents> = mutableContents.asStateFlow()

    /** The video that is played when the countdown is over; null while there is none. */
    val countdown: StateFlow<String?> = mutableCountdown.asStateFlow()

    val streams: List<StreamItem>
        get() = contents.value.streams

    val current: StreamItem?
        get() = contents.value.current

    /** Whether the videos are played from downloads. Online and offline videos don't mix. */
    @Volatile var isOffline = false

    /** Whether the next video starts by itself. */
    var isAutoplayOn: Boolean
        get() = settings().getBoolean(PreferenceKeys.AUTOPLAY, true)
        set(value) = settings().putBoolean(PreferenceKeys.AUTOPLAY, value)

    /** One of the constants below. */
    var repeatMode: Int
        get() = settings().getInt(PreferenceKeys.REPEAT_MODE, REPEAT_MODE_OFF)
        set(value) {
            settings().putInt(PreferenceKeys.REPEAT_MODE, value)
            change { this }
        }

    val nextId: String?
        get() = neighbour(1) { it.first() }

    val previousId: String?
        get() = neighbour(-1) { it.last() }

    /** With Repeat All, [atEnd] follows the last video or precedes the first. */
    private fun neighbour(offset: Int, atEnd: (List<StreamItem>) -> StreamItem): String? {
        val now = contents.value
        val item = now.streams.getOrNull(now.currentIndex + offset)
        val repeats = item == null && now.streams.isNotEmpty() && repeatMode == REPEAT_MODE_ALL
        return (if (repeats) atEnd(now.streams) else item)?.url?.toID()
    }

    /**
     * Something else is played.
     *
     * @param source goes on after the last video of the queue
     * @param keepsQueue whether that is a video of the queue
     * @param keepsPrevious whether the user can still go back to what was played before
     */
    fun open(
        source: QueueSource? = null,
        keepsQueue: Boolean = false,
        keepsPrevious: Boolean = false,
    ) {
        cancelCountdown()
        if (!keepsQueue) {
            forgetSource()
            change { if (keepsPrevious) withoutUpcoming() else QueueContents(id = id + 1) }
        }
        if (source != null) this.source.value = source
    }

    /** @param id does nothing if another queue was started since the one with that ID */
    fun clear(id: Int = contents.value.id) {
        if (contents.value.id == id) open()
    }

    /** Starts a queue of [streams], which are about to be played. */
    fun replace(streams: List<StreamItem>) {
        forgetSource()
        change { containing(streams).copy(id = id + 1) }
    }

    /** Moves or removes videos. */
    fun edit(transform: (List<StreamItem>) -> List<StreamItem>) = change {
        containing(transform(streams))
    }

    /** @param skipsExisting whether videos stay where they are, instead of moving to the end */
    fun add(items: List<StreamItem>, skipsExisting: Boolean = false) = change {
        adding(items, skipsExisting)
    }

    fun addAsNext(item: StreamItem) = change { addingNext(item) }

    fun addPlaylist(id: String, type: PlaylistType, onError: (Throwable) -> Unit = {}) {
        load(onError) { loader.pages(QueueSource.Playlist(id, type)).collect { addLoaded(it) } }
    }

    fun addVideo(videoId: String) {
        load {
            addLoaded(
                listOf(MediaServiceRepository.instance.getStreams(videoId).toStreamItem(videoId)),
            )
        }
    }

    /** [item] is being played, or about to be. */
    fun updateCurrent(item: StreamItem) {
        cancelCountdown()
        change { playing(item) }
        if (contents.value.isAtEnd) loadSource()
    }

    private fun loadSource() {
        val from = source.getAndUpdate { null } ?: return
        // the videos before and after the current one belong around it, unless there is an order
        // already, such as a shuffled one
        val hasOrder = streams.size > 1
        load({ source.compareAndSet(null, from) }) {
            loader.pages(from).collect { addLoaded(it, skipsExisting = hasOrder) }
        }
    }

    private suspend fun addLoaded(items: List<StreamItem>, skipsExisting: Boolean = false) {
        currentCoroutineContext().ensureActive()
        add(items, skipsExisting)
    }

    private fun load(onError: (Throwable) -> Unit = {}, block: suspend () -> Unit) {
        loading.launch {
            runCatching { block() }
                .onFailure { if (it is CancellationException) throw it else onError(it) }
        }
    }

    private fun forgetSource() {
        loading.coroutineContext.cancelChildren()
        source.value = null
    }

    /**
     * The current video has ended.
     *
     * @param related the videos related to it, of which one is played when the queue is over
     * @param isVisible whether its picture can be seen, and so could a countdown
     */
    fun afterVideo(related: List<StreamItem>, isVisible: Boolean): AfterVideo {
        cancelCountdown()
        val next = if (isAutoplayOn) nextId ?: firstRelated(related) else null
        return when {
            repeatMode == REPEAT_MODE_ONE -> AfterVideo.Replay
            next == null -> AfterVideo.Stop
            // repeating the whole queue comes back to it when it is the only one
            next == contents.value.currentId -> AfterVideo.Replay
            isVisible && AppSettings.AutoplayCountdown.read(settings()) -> {
                mutableCountdown.value = next
                AfterVideo.CountDown
            }
            else -> AfterVideo.Play(next)
        }
    }

    private fun firstRelated(related: List<StreamItem>): String? {
        if (isOffline || !canPlayRelated(AppSettings.RelatedVideos.read(settings()))) return null
        return related.firstOrNull { !it.isLive }?.url?.toID()
    }

    /** @return the video to play now, or null if the countdown was cancelled in the meantime */
    fun endCountdown(): String? = mutableCountdown.getAndUpdate { null }

    /** Playback stays stopped, or goes on with something else. */
    fun cancelCountdown() {
        mutableCountdown.value = null
    }

    private fun change(transform: QueueContents.() -> QueueContents) = mutableContents.update {
        it.transform().copy(revision = it.revision + 1)
    }

    companion object {
        const val REPEAT_MODE_OFF = 0
        const val REPEAT_MODE_ONE = 1
        const val REPEAT_MODE_ALL = 2

        val instance: PlaybackQueue by lazy { PlaybackQueue() }
    }
}
