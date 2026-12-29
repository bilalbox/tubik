package com.github.libretube.api

import com.github.libretube.api.obj.Segment
import com.github.libretube.extensions.sha256Sum

private val Categories =
    listOf(
        "sponsor",
        "intro",
        "selfpromo",
        "interaction",
        "outro",
        "filler",
        "music_offtopic",
        "preview",
        "exclusive_access",
        "hook",
        "poi_highlight",
    )

/** The server only answers with segments to skip if it isn't told what is wanted. */
private val ActionTypes = listOf(Segment.TYPE_SKIP, Segment.TYPE_HIGHLIGHT, Segment.TYPE_FULL)

/** So that the server isn't told which video it is, but gets a few others with the same start. */
private const val HashPrefixLength = 4

internal suspend fun ExternalApi.segmentsOf(videoId: String): List<Segment> =
    getSegments(videoId.sha256Sum().take(HashPrefixLength), Categories, ActionTypes)
        .firstOrNull { it.videoID == videoId }
        ?.segments
        .orEmpty()
