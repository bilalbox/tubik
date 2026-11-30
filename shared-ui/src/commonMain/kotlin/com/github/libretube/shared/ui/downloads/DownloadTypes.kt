package com.github.libretube.shared.ui.downloads

import com.github.libretube.db.obj.Download
import com.github.libretube.db.obj.DownloadPlaylistWithDownload
import com.github.libretube.db.obj.DownloadWithItems
import com.github.libretube.enums.FileType
import kotlinx.coroutines.flow.Flow

enum class DownloadTab {
    VIDEO,
    AUDIO,
    PLAYLIST,
}

/** Its position is the stored preference value. */
enum class DownloadSort {
    OLDEST,
    NEWEST,
    ALPHABETIC,
    DURATION,
    CHANNEL,
    SIZE;

    fun sort(all: List<DownloadWithItems>): List<DownloadWithItems> =
        when (this) {
            OLDEST -> all
            NEWEST -> all.reversed()
            ALPHABETIC -> all.sortedBy { it.download.title }
            DURATION -> all.sortedBy { it.download.duration }
            CHANNEL -> all.sortedBy { it.download.uploader }
            SIZE -> all.sortedBy { download -> download.downloadItems.sumOf { it.downloadSize } }
        }
}

/** Without their files, whose sizes aren't known here. */
fun List<Download>.sortedByDownloadSort(sort: DownloadSort): List<Download> =
    sort.sort(map { DownloadWithItems(it, emptyList()) }).map { it.download }

/** A download without any files yet counts as a video. */
val DownloadWithItems.tab: DownloadTab?
    get() =
        when {
            downloadItems.isEmpty() || downloadItems.any { it.type == FileType.VIDEO } ->
                DownloadTab.VIDEO
            downloadItems.any { it.type == FileType.AUDIO } -> DownloadTab.AUDIO
            else -> null
        }

data class DownloadRow(
    val entry: DownloadWithItems,
    val bytes: Map<Int, Long> = emptyMap(),
    val positionMillis: Long? = null,
) {
    val download: Download
        get() = entry.download

    val id: String
        get() = download.videoId

    val currentBytes: Long
        get() = bytes.values.sum()

    val totalBytes: Long
        get() = entry.downloadItems.sumOf { it.downloadSize }

    val isComplete: Boolean
        get() = totalBytes <= currentBytes && (totalBytes > 0 || unfinished.isEmpty())

    /** The files that aren't completely downloaded. The size of some is never known. */
    val unfinished: List<Int>
        get() =
            entry.downloadItems
                .filter {
                    val downloaded = bytes[it.id] ?: 0
                    if (it.downloadSize > 0) downloaded < it.downloadSize else downloaded == 0L
                }
                .map { it.id }
}

/**
 * A downloaded playlist, as far as it may be shown.
 *
 * @property title while some of its videos are hidden, a YouTube playlist isn't named: who owns it
 *   isn't known, and it may be a channel that isn't allowed
 * @property videoIds only of what is visible
 */
data class DownloadPlaylistRow(
    val id: String,
    val title: String,
    val description: String,
    val thumbnailPath: String?,
    val videoIds: Set<String>,
)

/** [visible] are the videos of [playlist] that the Allowlist doesn't hide. */
internal fun playlistRow(
    playlist: DownloadPlaylistWithDownload,
    visible: List<Download>,
): DownloadPlaylistRow {
    val info = playlist.downloadPlaylist
    val showsAll = visible.size == playlist.downloadVideos.size
    val isOwn = info.playlistId.toIntOrNull() != null
    val named = showsAll || isOwn
    return DownloadPlaylistRow(
        info.playlistId,
        if (named) info.title else visible.firstOrNull()?.title.orEmpty(),
        if (named) info.description.orEmpty() else "",
        if (showsAll) info.thumbnailPath else visible.firstOrNull()?.thumbnailPath,
        visible.mapTo(mutableSetOf()) { it.videoId },
    )
}

/** What happened to a file that is being downloaded. */
data class DownloadEvent(val itemId: Int, val isRunning: Boolean)

/** Downloading as the platform does it. */
interface DownloadController {
    val events: Flow<DownloadEvent>

    /** Pauses the files if any of them is being downloaded, else continues with all of them. */
    fun toggle(itemIds: List<Int>)

    fun resumeAll()

    /** How much of each file there is. May block. */
    fun bytes(entry: DownloadWithItems): Map<Int, Long>

    /** Deletes the files too. */
    suspend fun delete(entry: DownloadWithItems)
}
