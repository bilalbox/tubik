package com.github.libretube.desktop.player

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.github.libretube.api.MediaServiceRepository
import com.github.libretube.api.obj.Segment
import com.github.libretube.domain.SponsorBlock
import com.github.libretube.domain.SponsorBlockSegments
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Desktop SponsorBlock: fetch segments for the current item, offer Skip when inside a skippable
 * range (same rules as [SponsorBlockSegments]), never auto-skip.
 */
class DesktopSponsorBlock(
    private val scope: CoroutineScope,
    private val seekTo: (Long) -> Unit,
    private val io: CoroutineDispatcher = Dispatchers.IO,
    private val segmentsOf: suspend (String) -> List<Segment> = ::defaultSegments,
    private val onSegmentsLoaded: (List<Segment>) -> Unit = {},
) {
    var skipEnabled by mutableStateOf(true)
        private set

    var canSkip by mutableStateOf(false)
        private set

    private var segments: List<Segment> = emptyList()
    private var skippable: Segment? = null
    private var loadJob: Job? = null

    fun toggleSkipEnabled() {
        skipEnabled = !skipEnabled
        if (!skipEnabled) {
            canSkip = false
            skippable = null
        }
    }

    fun load(videoId: String) {
        clear()
        loadJob = scope.launch {
            val loaded =
                withContext(io) { runCatching { segmentsOf(videoId) }.getOrDefault(emptyList()) }
            segments = loaded
            onSegmentsLoaded(loaded)
        }
    }

    fun clear() {
        loadJob?.cancel()
        loadJob = null
        segments = emptyList()
        skippable = null
        canSkip = false
    }

    fun sync(positionMs: Long) {
        if (!skipEnabled) {
            canSkip = false
            skippable = null
            return
        }
        skippable = SponsorBlockSegments.currentSkippable(positionMs, segments)
        canSkip = skippable != null
    }

    fun skip() {
        val segment = skippable ?: return
        val endMs = SponsorBlockSegments.boundsMs(segment).second
        seekTo(endMs)
        canSkip = false
        skippable = null
    }

    companion object {
        private suspend fun defaultSegments(videoId: String): List<Segment> =
            MediaServiceRepository.instance.getSegments(videoId, SponsorBlock.CATEGORIES).segments
    }
}
