package com.github.libretube.api.obj

import com.github.libretube.db.obj.DownloadItem
import com.github.libretube.db.obj.DownloadSponsorBlockSegment
import com.github.libretube.db.obj.LocalPlaylistItem
import com.github.libretube.db.obj.Series
import com.github.libretube.db.obj.SubscriptionsFeedItem
import com.github.libretube.db.obj.WatchHistoryItem
import com.github.libretube.enums.FileType
import com.github.libretube.extensions.toID
import com.github.libretube.extensions.toLocalDate

fun StreamItem.toLocalPlaylistItem(playlistId: String): LocalPlaylistItem =
    LocalPlaylistItem(
        playlistId = playlistId.toInt(),
        videoId = requireNotNull(url) { "StreamItem.url is required" }.toID(),
        title = title,
        thumbnailUrl = thumbnail,
        uploader = uploaderName,
        uploaderUrl = uploaderUrl,
        uploaderAvatar = uploaderAvatar,
        uploadDate = uploadedDate,
        duration = duration,
    )

fun StreamItem.toFeedItem(): SubscriptionsFeedItem =
    SubscriptionsFeedItem(
        videoId = requireNotNull(url) { "StreamItem.url is required" }.toID(),
        title = title,
        thumbnail = thumbnail,
        uploaderName = uploaderName,
        uploaded = uploaded,
        uploaderAvatar = uploaderAvatar,
        uploaderUrl = uploaderUrl,
        duration = duration,
        uploaderVerified = uploaderVerified ?: false,
        shortDescription = shortDescription,
        views = views,
        isShort = isShort,
    )

fun StreamItem.toWatchHistoryItem(videoId: String): WatchHistoryItem =
    WatchHistoryItem(
        videoId = videoId,
        title = title,
        uploadDate = uploaded.toLocalDate(),
        uploader = uploaderName,
        uploaderUrl = uploaderUrl?.toID(),
        uploaderAvatar = uploaderAvatar,
        thumbnailUrl = thumbnail,
        duration = duration,
    )

fun PipedStream.toDownloadItem(fileType: FileType, videoId: String): DownloadItem =
    DownloadItem(
        type = fileType,
        videoId = videoId,
        fileName = buildDownloadFileName(videoId),
        path = "",
        format = format,
        quality = quality,
        language = audioTrackLocale,
        downloadSize = contentLength,
    )

fun Subtitle.toDownloadItem(videoId: String): DownloadItem =
    DownloadItem(
        type = FileType.SUBTITLE,
        videoId = videoId,
        fileName = "${videoId}_${code}.srt",
        path = "",
        language = code,
    )

fun Segment.toDownloadSegment(videoId: String): DownloadSponsorBlockSegment =
    DownloadSponsorBlockSegment(
        uuid = uuid,
        videoId = videoId,
        startTime = segmentStartAndEnd.first,
        endTime = segmentStartAndEnd.second,
        actionType = actionType,
        category = category,
        description = description,
        locked = locked,
        videoDuration = videoDuration.toFloat(),
        votes = votes,
    )

fun Playlist.toSeries(playlistId: String): Series =
    Series(
        playlistId = playlistId,
        playlistName = name,
        thumbnailUrl = thumbnailUrl,
        uploader = uploader,
        uploaderAvatar = uploaderAvatar,
        uploaderUrl = uploaderUrl,
        videos = videos,
    )
