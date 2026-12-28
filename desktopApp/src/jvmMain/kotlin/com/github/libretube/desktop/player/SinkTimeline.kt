package com.github.libretube.desktop.player

import kotlin.math.max

/**
 * Where the DSP delay and the playback speed change on the sink timeline, and the source time they
 * add up to. Each segment's source time accumulates at that segment's own speed; segments already
 * played are retired into a running total. Guarded by [AudioPipeline]'s lock.
 */
internal class SinkTimeline {
    private val segments = ArrayDeque<SinkSegment>()
    private var retiredSourceFrames = 0.0
    private var retiredSinkFrame = 0L

    /** Starts a segment at [firstSinkFrame] if the delay or speed differ from the last one. */
    fun mark(firstSinkFrame: Long, delayFrames: Int, speed: Float) {
        val last = segments.lastOrNull()
        if (last == null || last.delayFrames != delayFrames || last.speed != speed) {
            segments.addLast(SinkSegment(firstSinkFrame, delayFrames, speed))
        }
    }

    /** Forgets segments not yet played from [sinkFrame] on (their audio was flushed). */
    fun dropFrom(sinkFrame: Long) {
        segments.removeAll { it.firstSinkFrame >= sinkFrame }
    }

    fun clear() {
        segments.clear()
        retiredSourceFrames = 0.0
        retiredSinkFrame = 0L
    }

    /** Source frames heard at sink frame [played], net of the DSP delay then playing. */
    fun sourceFramesAt(played: Long, skippedFrames: Long): Long {
        while (segments.size > 1 && segments[1].firstSinkFrame <= played) {
            val retired = segments.removeFirst()
            if (retiredSinkFrame == 0L && retired.firstSinkFrame > 0L) {
                retiredSourceFrames += retired.firstSinkFrame.toDouble()
            }
            val nextStart = segments[0].firstSinkFrame
            val segStart = maxOf(retired.firstSinkFrame, retiredSinkFrame)
            if (nextStart > segStart) {
                retiredSourceFrames += (nextStart - segStart) * retired.speed
            }
            retiredSinkFrame = maxOf(retiredSinkFrame, nextStart)
        }
        var source = skippedFrames.toDouble() + retiredSourceFrames
        if (segments.isEmpty()) {
            source += max(0L, played - retiredSinkFrame).toDouble()
        } else {
            val first = segments.first().firstSinkFrame
            if (retiredSinkFrame == 0L && played > 0 && first > 0) {
                source += minOf(played, first).toDouble()
            }
            for (i in segments.indices) {
                val seg = segments[i]
                val segEnd =
                    if (i + 1 < segments.size) segments[i + 1].firstSinkFrame else Long.MAX_VALUE
                val from = max(seg.firstSinkFrame, retiredSinkFrame)
                val to = minOf(played, segEnd)
                if (to > from) source += (to - from) * seg.speed
            }
        }
        val delay = segments.firstOrNull()?.takeIf { played >= it.firstSinkFrame }?.delayFrames ?: 0
        return (source - delay).toLong()
    }

    /** Source frames the sink frames [from] until [to] stand for, at the speed of each segment. */
    fun sourceFramesBetween(from: Long, to: Long): Long {
        val firstFrame = segments.firstOrNull()?.firstSinkFrame ?: to
        var source = (minOf(to, firstFrame) - from).coerceAtLeast(0L).toDouble()
        for ((index, segment) in segments.withIndex()) {
            val end = segments.getOrNull(index + 1)?.firstSinkFrame ?: Long.MAX_VALUE
            val length = minOf(to, end) - maxOf(from, segment.firstSinkFrame)
            if (length > 0L) source += length * segment.speed.toDouble()
        }
        return source.toLong()
    }

    private data class SinkSegment(
        val firstSinkFrame: Long,
        val delayFrames: Int,
        val speed: Float,
    )
}
