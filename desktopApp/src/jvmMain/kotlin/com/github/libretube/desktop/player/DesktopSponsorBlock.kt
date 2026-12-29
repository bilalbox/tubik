package com.github.libretube.desktop.player

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.github.libretube.domain.SegmentSource
import com.github.libretube.domain.SkipSegments
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

/** Loads the [SkipSegments] of the current video and offers Skip while it is inside one. */
class DesktopSponsorBlock(
    private val scope: CoroutineScope,
    private val source: SegmentSource,
    private val seekTo: (Long) -> Unit,
    private val onChanged: (SkipSegments) -> Unit = {},
) {
    var segments by mutableStateOf(SkipSegments())
        private set

    private var skipTarget by mutableStateOf<Long?>(null)

    val canSkip: Boolean
        get() = skipTarget != null

    private var loadJob: Job? = null

    fun toggle() {
        segments = segments.toggled()
        // it is offered again with the next sync
        skipTarget = null
    }

    fun load(videoId: String, isDownload: Boolean) {
        loadJob?.cancel()
        change(segments.forVideo(videoId))
        loadJob = scope.launch { change(segments.loaded(source.load(videoId, isDownload))) }
    }

    fun clear() {
        loadJob?.cancel()
        change(SkipSegments())
    }

    fun sync(positionMs: Long) {
        skipTarget = segments.skipTarget(positionMs)
    }

    fun skip() {
        seekTo(skipTarget ?: return)
        skipTarget = null
    }

    private fun change(segments: SkipSegments) {
        this.segments = segments
        skipTarget = null
        onChanged(segments)
    }
}
