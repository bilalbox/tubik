package com.github.libretube.shared.ui.playlist

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.github.libretube.api.obj.Playlists
import com.github.libretube.api.obj.StreamItem
import com.github.libretube.domain.PlaybackQueue
import com.github.libretube.util.AccessControl
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch

/** Where the user's playlists are kept. */
interface PlaylistStore {
    suspend fun playlists(): List<Playlists>

    /** @return the new playlist, or null if it couldn't be created */
    suspend fun create(name: String): String?

    /** @return the new playlist, which is a copy of [id] */
    suspend fun clone(id: String): String?

    suspend fun rename(id: String, name: String): Boolean

    suspend fun describe(id: String, description: String): Boolean

    suspend fun delete(id: String): Boolean

    suspend fun add(id: String, videos: List<StreamItem>)

    suspend fun import(name: String, videoIds: List<String>)
}

enum class PlaylistNotice {
    CREATED,
    CLONED,
    SUCCESS,
    FAIL,
    SERVER_ERROR,
    UNKNOWN_ERROR,
}

/** What changed, so that what shows playlists shows them again. */
sealed interface PlaylistChange {
    data class Created(val id: String) : PlaylistChange

    data class Renamed(val name: String) : PlaylistChange

    data class Described(val description: String) : PlaylistChange

    data class Deleted(val id: String) : PlaylistChange
}

interface PlaylistEditHost {
    fun tell(notice: PlaylistNotice)

    /** An error that is told as it is. */
    fun tell(error: String)

    fun tellAdded(playlistName: String)

    fun onChanged(change: PlaylistChange)
}

/** Why what was typed isn't taken. */
enum class PlaylistInputError {
    EMPTY_NAME,
    EMPTY_DESCRIPTION,
    INVALID_URL,
}

/**
 * Changes the user's playlists. What it starts goes on when the dialog is closed, so [scope] must
 * outlive that.
 */
class PlaylistEditor(
    private val scope: CoroutineScope,
    private val store: PlaylistStore,
    private val accessControl: AccessControl,
    private val host: PlaylistEditHost,
) {
    /** Null while they are loaded. */
    var playlists by mutableStateOf<List<Playlists>?>(null)
        private set

    /** The one that was added to last, or created last. */
    var selected by mutableStateOf<String?>(null)

    fun load() {
        scope.launch {
            playlists =
                attempt({ host.tell(PlaylistNotice.UNKNOWN_ERROR) }) {
                        store.playlists().filterNot { it.name.isNullOrEmpty() }
                    }
                    .orEmpty()
        }
    }

    /** @return why nothing is done, or null if it is done */
    fun create(name: String): PlaylistInputError? {
        if (name.isEmpty()) return PlaylistInputError.EMPTY_NAME
        scope.launch {
            val id = attempt({}) { store.create(name) }
            host.tell(if (id != null) PlaylistNotice.CREATED else PlaylistNotice.UNKNOWN_ERROR)
            id?.let(::created)
        }
        return null
    }

    fun clone(url: String): PlaylistInputError? {
        val id = playlistIdOf(url) ?: return PlaylistInputError.INVALID_URL
        scope.launch {
            val clone = attempt({}) { store.clone(id) }
            host.tell(if (clone != null) PlaylistNotice.CLONED else PlaylistNotice.SERVER_ERROR)
            clone?.let(::created)
        }
        return null
    }

    private fun created(id: String) {
        selected = id
        host.onChanged(PlaylistChange.Created(id))
        load()
    }

    fun rename(id: String, old: String, new: String): PlaylistInputError? {
        if (new.isEmpty()) return PlaylistInputError.EMPTY_NAME
        if (new != old) {
            change({ store.rename(id, new) }, PlaylistChange.Renamed(new))
        }
        return null
    }

    fun describe(id: String, old: String, new: String): PlaylistInputError? {
        if (new.isEmpty()) return PlaylistInputError.EMPTY_DESCRIPTION
        if (new != old) {
            change({ store.describe(id, new) }, PlaylistChange.Described(new))
        }
        return null
    }

    private fun change(write: suspend () -> Boolean, change: PlaylistChange) {
        scope.launch {
            val isDone = attempt({ it.message?.let(host::tell) }, write) ?: return@launch
            host.tell(if (isDone) PlaylistNotice.SUCCESS else PlaylistNotice.SERVER_ERROR)
            if (isDone) host.onChanged(change)
        }
    }

    fun delete(id: String) {
        scope.launch {
            val isDone = attempt({}) { store.delete(id) } == true
            host.tell(if (isDone) PlaylistNotice.SUCCESS else PlaylistNotice.FAIL)
            // the playlist may be gone anyway
            host.onChanged(PlaylistChange.Deleted(id))
        }
    }

    /**
     * @param video null for the whole queue, of which only what the Allowlist allows is added
     * @return whether the dialog can be closed
     */
    fun add(playlist: Playlists, video: StreamItem?) {
        val id = playlist.id ?: return
        selected = id
        scope.launch {
            val isDone =
                attempt({ host.tell(PlaylistNotice.UNKNOWN_ERROR) }) {
                    val videos = video?.let(::listOf) ?: queue()
                    require(videos.isNotEmpty())
                    store.add(id, videos)
                } != null
            if (isDone) host.tellAdded(playlist.name.orEmpty())
        }
    }

    /** The queue can have videos from before the Allowlist was turned on, which are left out. */
    private suspend fun queue(): List<StreamItem> =
        accessControl.snapshot().filterStreamItems(PlaybackQueue.instance.streams)

    fun import(name: String, videoIds: List<String>) {
        scope.launch {
            attempt({ it.message?.let(host::tell) }) { store.import(name, videoIds) }
                ?.let { host.tell(PlaylistNotice.CREATED) }
        }
    }

    companion object {
        /** The playlist of a link to it, such as `https://www.youtube.com/playlist?list=PL1`. */
        fun playlistIdOf(url: String): String? {
            val isLink = url.startsWith("http://") || url.startsWith("https://")
            val query = url.substringAfter('?', "").substringBefore('#')
            val list = query.split('&').firstOrNull { it.startsWith("list=") }
            return list?.removePrefix("list=")?.takeIf { isLink && it.isNotEmpty() }
        }
    }
}

private suspend fun <T> attempt(onError: (Throwable) -> Unit, block: suspend () -> T): T? =
    runCatching {
        block()
    }
    .onFailure {
        if (it is CancellationException) throw it
        onError(it)
    }
    .getOrNull()
