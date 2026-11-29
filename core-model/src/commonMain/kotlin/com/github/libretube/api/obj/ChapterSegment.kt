package com.github.libretube.api.obj

import kotlinx.serialization.Serializable
import kotlinx.serialization.Transient

@Serializable
data class ChapterSegment(
    val title: String,
    val image: String = "",
    val start: Long,
    // Used only for video highlights
    @Transient val isHighlight: Boolean = false,
) {
    companion object {
        /** Length to show for a highlight in seconds */
        const val HIGHLIGHT_LENGTH = 10L
    }
}
