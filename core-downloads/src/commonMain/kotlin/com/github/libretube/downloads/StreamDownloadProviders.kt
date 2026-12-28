package com.github.libretube.downloads

import com.github.libretube.api.obj.PipedStream
import com.github.libretube.api.obj.Streams
import com.github.libretube.db.obj.DownloadItem
import com.github.libretube.enums.FileType
import okhttp3.HttpUrl.Companion.toHttpUrl

/** Picks the stream a [DownloadItem] asks for and the [DownloadProvider] that can fetch it. */
internal class StreamDownloadProviders(
    private val store: DownloadEngineStore,
    private val streamSource: DownloadStreamSource,
    private val onSelectionFailed: suspend (id: Int, logMessage: String, message: String) -> Unit,
) {
    /** Null, after reporting it, when [streams] has no match for [item]. */
    suspend fun create(
        item: DownloadItem,
        streams: Streams,
    ): DownloadProvider? {
        val transportContext = streamSource.transportContext(item.videoId)
        val persistItem: suspend (DownloadItem) -> Unit = { store.updateDownloadItem(it) }
        return if (item.type == FileType.SUBTITLE) {
            // subtitles are always plain files and don't use SABR
            val subtitleUrl = streams.subtitles.firstOrNull { it.code == item.language }?.url
            if (subtitleUrl == null) {
                onSelectionFailed(
                    item.id,
                    "No matching subtitle found for language ${item.language}",
                    "No matching subtitle found",
                )
                null
            } else {
                RawByteStreamDownloadProvider(
                    subtitleUrl.toHttpUrl(),
                    transportContext,
                    persistItem = persistItem,
                )
            }
        } else {
            val selectedStream = selectMatchingStream(streams, item)
            val streamUrl = selectedStream?.url
            when {
                selectedStream == null -> {
                    onSelectionFailed(
                        item.id,
                        "No matching stream found for ${item.fileName} " +
                            "format=${item.format} quality=${item.quality}",
                        "No matching stream found",
                    )
                    null
                }
                streamUrl?.startsWith("http") == true ->
                    RawByteStreamDownloadProvider(
                        streamUrl.toHttpUrl(),
                        transportContext,
                        persistItem = persistItem,
                    )
                else ->
                    SabrDownloadProvider(
                        item,
                        streams,
                        selectedStream,
                        transportContext,
                        persistProgress = persistItem,
                    )
            }
        }
    }

    private fun selectMatchingStream(streams: Streams, item: DownloadItem): PipedStream? {
        val streamList =
            when (item.type) {
                FileType.AUDIO -> streams.audioStreams
                FileType.VIDEO -> streams.videoStreams
                FileType.SUBTITLE -> null
            } ?: return null

        return streamList.find {
            it.format == item.format &&
                it.quality == item.quality &&
                (item.language.isNullOrEmpty() || it.audioTrackLocale == item.language)
        }
            ?: streamList.find { it.format == item.format && it.quality == item.quality }
            ?: streamList.find { it.quality == item.quality }
            ?: streamList.firstOrNull()
    }
}
