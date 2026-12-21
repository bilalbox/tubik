package com.github.libretube.helpers

import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.exoplayer.LoadControl
import androidx.media3.exoplayer.analytics.PlayerId
import androidx.media3.exoplayer.source.MediaSource
import androidx.media3.exoplayer.source.SinglePeriodTimeline
import androidx.media3.exoplayer.source.TrackGroupArray
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

@androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
class PlayerLoadControlTest {
    @Test
    fun `a full heap budget never stops loading below the minimum forward buffer`() {
        // A high-bitrate video fills 32 MB with its 30 s back buffer alone; refusing to load then
        // drains the forward buffer and the player is stuck buffering for good.
        val loadControl: LoadControl = PlayerFactory.getLoadControl(bufferingGoalMs = 50_000)
        val playerId = PlayerId.UNSET
        loadControl.onPrepared(playerId)
        val timeline = longTimeline()
        val allocator = loadControl.getAllocator(playerId)
        val allocations =
            Array(PlayerFactory.TARGET_BUFFER_BYTES / allocator.individualAllocationLength) {
                allocator.allocate()
            }

        val starvedParams =
            loadParameters(
                playerId,
                timeline,
                bufferedDurationUs = 0L,
                rebuffering = true,
            )
        loadControl.onTracksSelected(starvedParams, TrackGroupArray.EMPTY, emptyArray())
        assertTrue(loadControl.shouldContinueLoading(starvedParams))

        allocations.forEach { allocator.release(it) }
        loadControl.onReleased(playerId)
    }

    @Test
    fun `the offline player keeps no back buffer`() {
        val loadControl = PlayerFactory.getLoadControl(bufferingGoalMs = 50_000, isOffline = true)
        loadControl.onPrepared(PlayerId.UNSET)
        assertEquals(0L, loadControl.getBackBufferDurationUs(PlayerId.UNSET))
        loadControl.onReleased(PlayerId.UNSET)
    }

    private fun longTimeline() =
        SinglePeriodTimeline(
            /* durationUs = */ 600_000_000L,
            /* isSeekable = */ true,
            /* isDynamic = */ false,
            /* useLiveConfiguration = */ false,
            /* manifest = */ null,
            MediaItem.Builder().build(),
        )

    private fun loadParameters(
        playerId: PlayerId,
        timeline: SinglePeriodTimeline,
        bufferedDurationUs: Long,
        rebuffering: Boolean,
    ) =
        LoadControl.Parameters(
            playerId,
            timeline,
            MediaSource.MediaPeriodId(timeline.getUidOfPeriod(0)),
            /* playbackPositionUs = */ 0L,
            bufferedDurationUs,
            /* playbackSpeed = */ 1.0f,
            /* playWhenReady = */ true,
            rebuffering,
            /* targetLiveOffsetUs = */ C.TIME_UNSET,
            /* lastRebufferRealtimeMs = */ C.TIME_UNSET,
        )
}
