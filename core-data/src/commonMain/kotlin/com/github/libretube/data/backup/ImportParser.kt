package com.github.libretube.data.backup

import com.github.libretube.api.JsonHelper
import com.github.libretube.api.obj.Playlist
import com.github.libretube.api.obj.Subscription
import com.github.libretube.constants.YouTubeUrls
import com.github.libretube.db.obj.WatchHistoryItem
import com.github.libretube.enums.ImportFormat
import com.github.libretube.extensions.toID
import com.github.libretube.obj.FreeTubeImportPlaylist
import com.github.libretube.obj.FreeTubeVideo
import com.github.libretube.obj.FreetubeSubscription
import com.github.libretube.obj.FreetubeSubscriptions
import com.github.libretube.obj.NewPipeSubscription
import com.github.libretube.obj.NewPipeSubscriptions
import com.github.libretube.obj.PipedImportPlaylist
import com.github.libretube.obj.PipedPlaylistFile
import com.github.libretube.obj.YouTubeWatchHistoryFileItem
import kotlinx.serialization.encodeToString

object ImportParser {
    private const val VIDEO_ID_LENGTH = 11
    private const val CHANNEL_ID_LENGTH = 24
    private const val IMPORT_THUMBNAIL_QUALITY = "mqdefault"
    private const val YOUTUBE_IMG_URL = "https://img.youtube.com"

    fun parseSubscriptions(content: String, format: ImportFormat): List<String> =
        when (format) {
            ImportFormat.NEWPIPE ->
                JsonHelper.json.decodeFromString<NewPipeSubscriptions>(content).subscriptions.map {
                    it.url.toID()
                }

            ImportFormat.FREETUBE ->
                JsonHelper.json.decodeFromString<FreetubeSubscriptions>(content).subscriptions.map {
                    it.url.toID()
                }

            ImportFormat.YOUTUBECSV ->
                content
                    .lineSequence()
                    .map { line -> line.substringBefore(",") }
                    .filter { channelId -> channelId.length == CHANNEL_ID_LENGTH }
                    .toList()

            else ->
                throw IllegalArgumentException("Unsupported subscription import format: $format")
        }

    fun formatSubscriptions(subscriptions: List<Subscription>, format: ImportFormat): String =
        when (format) {
            ImportFormat.NEWPIPE -> {
                val channels = subscriptions.map {
                    NewPipeSubscription(
                        it.name,
                        0,
                        "${YouTubeUrls.YOUTUBE_FRONTEND_URL}/channel/${it.url}",
                    )
                }
                JsonHelper.json.encodeToString(NewPipeSubscriptions(subscriptions = channels))
            }

            ImportFormat.FREETUBE -> {
                val channels = subscriptions.map {
                    FreetubeSubscription(
                        it.name,
                        "",
                        "${YouTubeUrls.YOUTUBE_FRONTEND_URL}/channel/${it.url}",
                    )
                }
                JsonHelper.json.encodeToString(FreetubeSubscriptions(subscriptions = channels))
            }

            else ->
                throw IllegalArgumentException("Unsupported subscription export format: $format")
        }

    fun parsePlaylists(
        content: String,
        format: ImportFormat,
        fallbackName: String,
        extractVideoIdFromUrl: (String) -> String?,
    ): List<PipedImportPlaylist> =
        when (format) {
            ImportFormat.PIPED -> parsePipedPlaylists(content)
            ImportFormat.FREETUBE -> parseFreeTubePlaylists(content)
            ImportFormat.YOUTUBECSV -> parseYouTubeCsvPlaylist(content, fallbackName)
            ImportFormat.URLSORIDS ->
                parseUrlsOrIdsPlaylist(content, fallbackName, extractVideoIdFromUrl)
            else -> throw IllegalArgumentException("Unsupported playlist import format: $format")
        }

    private fun parsePipedPlaylists(content: String): List<PipedImportPlaylist> {
        val playlists =
            JsonHelper.json.decodeFromString<PipedPlaylistFile>(content).playlists.toMutableList()
        playlists.forEach { playlist ->
            playlist.videos = playlist.videos.map { it.takeLast(VIDEO_ID_LENGTH) }
        }
        return playlists
    }

    private fun parseFreeTubePlaylists(content: String): List<PipedImportPlaylist> {
        val freeTubePlaylists =
            runCatching {
                content
                    .lines()
                    .filter { it.isNotEmpty() }
                    .map { line ->
                        JsonHelper.json.decodeFromString<FreeTubeImportPlaylist>(line)
                    }
            }
                .getOrNull()
                ?: runCatching {
                    listOf(JsonHelper.json.decodeFromString<FreeTubeImportPlaylist>(content))
                }
                    .getOrNull()
                    .orEmpty()

        return freeTubePlaylists.map { playlist ->
            PipedImportPlaylist(playlist.name, null, null, playlist.videos.map { it.videoId })
        }
    }

    private fun parseYouTubeCsvPlaylist(
        content: String,
        fallbackName: String,
    ): List<PipedImportPlaylist> {
        val lines = content.lines()
        if (lines.size < 2) return emptyList()

        val headerName = lines[1].split(",").reversed().getOrNull(2)?.takeIf { it.isNotBlank() }
        val startIndex =
            if (headerName == null) {
                1
            } else {
                var splitIndex = lines.indexOfFirst { it.isBlank() }
                while (lines.getOrNull(splitIndex)?.isBlank() == true) {
                    splitIndex++
                }
                splitIndex + 2
            }

        val videos =
            if (startIndex >= lines.size) {
                emptyList()
            } else {
                lines
                    .subList(startIndex, lines.size)
                    .asSequence()
                    .filter { it.isNotBlank() }
                    .mapNotNull { line ->
                        line.split(",").firstOrNull()?.takeIf { it.isNotBlank() }?.trim()
                    }
                    .map { it.takeLast(VIDEO_ID_LENGTH) }
                    .toList()
            }
        return if (videos.isEmpty() && startIndex >= lines.size) {
            emptyList()
        } else {
            listOf(PipedImportPlaylist(name = headerName ?: fallbackName, videos = videos))
        }
    }

    private fun parseUrlsOrIdsPlaylist(
        content: String,
        fallbackName: String,
        extractVideoIdFromUrl: (String) -> String?,
    ): List<PipedImportPlaylist> {
        val videos =
            content
                .lines()
                .flatMap { it.split(",") }
                .map { it.trim() }
                .filter { it.isNotEmpty() }
                .mapNotNull { entry ->
                    if (entry.length == VIDEO_ID_LENGTH) entry else extractVideoIdFromUrl(entry)
                }
        return if (videos.isEmpty()) {
            emptyList()
        } else {
            listOf(PipedImportPlaylist(name = fallbackName, videos = videos))
        }
    }

    fun formatPlaylists(playlists: List<Playlist>, format: ImportFormat): String =
        when (format) {
            ImportFormat.PIPED -> {
                val playlistFile =
                    PipedPlaylistFile(
                        playlists =
                            playlists.map { playlist ->
                                val videos =
                                    playlist.relatedStreams.mapNotNull { item ->
                                        item.url?.let {
                                            "${YouTubeUrls.YOUTUBE_FRONTEND_URL}/watch?v=${it.toID()}"
                                        }
                                    }
                                PipedImportPlaylist(playlist.name, "playlist", "private", videos)
                            },
                    )
                JsonHelper.json.encodeToString(playlistFile)
            }

            ImportFormat.FREETUBE ->
                playlists
                    .map { playlist ->
                        val videos =
                            playlist.relatedStreams.map { videoInfo ->
                                FreeTubeVideo(
                                    videoId = videoInfo.url.orEmpty().toID(),
                                    title = videoInfo.title.orEmpty(),
                                    author = videoInfo.uploaderName.orEmpty(),
                                    authorId = videoInfo.uploaderUrl.orEmpty().toID(),
                                    lengthSeconds = videoInfo.duration ?: 0L,
                                )
                            }
                        FreeTubeImportPlaylist(playlist.name.orEmpty(), videos)
                    }
                    .joinToString("\n") { JsonHelper.json.encodeToString(it) }

            ImportFormat.URLSORIDS ->
                playlists
                    .flatMap { it.relatedStreams }
                    .mapNotNull { item ->
                        item.url?.let {
                            "${YouTubeUrls.YOUTUBE_FRONTEND_URL}/watch?v=${it.toID()}"
                        }
                    }
                    .joinToString("\n")

            else -> throw IllegalArgumentException("Unsupported playlist export format: $format")
        }

    fun parseWatchHistory(content: String, format: ImportFormat): List<WatchHistoryItem> =
        when (format) {
            ImportFormat.YOUTUBEJSON ->
                JsonHelper.json
                    .decodeFromString<List<YouTubeWatchHistoryFileItem>>(content)
                    .filter {
                        it.activityControls.isNotEmpty() &&
                            it.subtitles.isNotEmpty() &&
                            it.titleUrl.isNotEmpty()
                    }
                    .reversed()
                    .map { item ->
                        val videoId = item.titleUrl.takeLast(VIDEO_ID_LENGTH)
                        WatchHistoryItem(
                            videoId = videoId,
                            title = item.title.replaceFirst("Watched ", ""),
                            uploader = item.subtitles.firstOrNull()?.name,
                            uploaderUrl =
                                item.subtitles.firstOrNull()?.url?.let { url ->
                                    url.substring(url.length - CHANNEL_ID_LENGTH)
                                },
                            thumbnailUrl =
                                "$YOUTUBE_IMG_URL/vi/$videoId/$IMPORT_THUMBNAIL_QUALITY.jpg",
                        )
                    }

            else -> emptyList()
        }
}
