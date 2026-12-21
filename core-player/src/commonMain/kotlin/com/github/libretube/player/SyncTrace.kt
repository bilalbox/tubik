package com.github.libretube.player

import java.util.concurrent.atomic.AtomicLongArray

/**
 * Plan 048 step 5: a fixed-size local history of playback-sync snapshots for debug builds.
 *
 * Writers must not overlap (one thread, or always under one lock): they fill fields with [set] and
 * call [record]. Periodic samples are limited to one per [intervalNs]; transitions (flush, mute,
 * failure, end of stream) are always kept. Every array is allocated here, so recording allocates
 * nothing; only [dump] builds strings. Values that are not available stay [UNKNOWN] rather than
 * zero. Times come from one monotonic clock relative to construction, so snapshots from different
 * threads' counters line up.
 *
 * No content identifiers, URLs or audio are stored: only frame counts, rates and states.
 */
/**
 * A monotonic clock in nanoseconds. Unlike `() -> Long`, reading it boxes nothing, so recording
 * allocates nothing even before the JIT optimizes it.
 */
fun interface NanoClock {
    fun nanoTime(): Long
}

class SyncTrace(
    val capacity: Int = DEFAULT_CAPACITY,
    private val intervalNs: Long = DEFAULT_INTERVAL_NS,
    private val clockNs: NanoClock = NanoClock { System.nanoTime() },
    private val sink: ((String) -> Unit)? = null,
) {
    /** Why a snapshot was taken. */
    enum class Event {
        SAMPLE,
        FLUSH,
        STALL_MUTE,
        STALL_CLEAR,
        FAILURE,
        OVERLOAD,
        END_OF_STREAM,
    }

    /** Snapshot fields; frame counts are per stream generation unless noted. */
    enum class Field {
        GENERATION,
        SPEED_PERMILLE,
        INPUT_RATE,
        OUTPUT_RATE,
        SOURCE_FRAMES,
        DELIVERED_FRAMES,
        OWED_FRAMES,
        QUEUED_INPUT_FRAMES,
        QUEUED_OUTPUT_FRAMES,
        QUEUED_SLOTS_HIGH_WATER,
        PRESSURE_EPISODES,
        REJECTED_ATTEMPTS,
        SILENCE_FRAMES,
        FAILURES,
        PLAYED_FRAMES,
        CLOCK_FRAMES,
        LATENCY_FRAMES,
        RTF_P50_PERMILLE,
        RTF_P95_PERMILLE,
        RTF_P99_PERMILLE,
        FLAGS,
    }

    private val fieldCount = Field.entries.size
    private val scratch = LongArray(fieldCount) { UNKNOWN }
    private val times = LongArray(capacity)
    private val events = IntArray(capacity)
    private val values = LongArray(capacity * fieldCount)
    private val originNs = clockNs.nanoTime()
    private var lastSampleNs = Long.MIN_VALUE
    private var recorded = 0L

    init {
        require(capacity > 0) { "capacity must be positive" }
    }

    /** Snapshots currently held (at most [capacity]; older ones are overwritten). */
    val size: Int
        get() = minOf(recorded, capacity.toLong()).toInt()

    /** Snapshots recorded since construction, including overwritten ones. */
    val totalRecorded: Long
        get() = recorded

    /** Whether a periodic [Event.SAMPLE] is due; cheap enough to call on every buffer. */
    fun isSampleDue(): Boolean =
        lastSampleNs == Long.MIN_VALUE || clockNs.nanoTime() - lastSampleNs >= intervalNs

    operator fun set(field: Field, value: Long) {
        scratch[field.ordinal] = value
    }

    /** Sets [Field.SPEED_PERMILLE] from a playback speed factor. */
    fun setSpeed(speed: Float) {
        this[Field.SPEED_PERMILLE] = kotlin.math.round(speed * PERMILLE).toLong()
    }

    /** Sets the real-time-factor p50/p95/p99 fields from [histogram]. */
    fun setRealTimeFactor(histogram: RealTimeFactorHistogram) {
        this[Field.RTF_P50_PERMILLE] = histogram.quantilePermille(P50)
        this[Field.RTF_P95_PERMILLE] = histogram.quantilePermille(P95)
        this[Field.RTF_P99_PERMILLE] = histogram.quantilePermille(P99)
    }

    /** Stores the fields set since the last record as one snapshot, then clears them. */
    fun record(event: Event) {
        val now = clockNs.nanoTime()
        if (event == Event.SAMPLE) lastSampleNs = now
        val slot = (recorded % capacity).toInt()
        times[slot] = now - originNs
        events[slot] = event.ordinal
        scratch.copyInto(values, slot * fieldCount)
        scratch.fill(UNKNOWN)
        recorded++
    }

    /** Field [field] of the [index]th held snapshot, oldest first. */
    fun valueAt(index: Int, field: Field): Long = values[slotOf(index) * fieldCount + field.ordinal]

    fun eventAt(index: Int): Event = Event.entries[events[slotOf(index)]]

    fun elapsedNsAt(index: Int): Long = times[slotOf(index)]

    /** All held snapshots as text, oldest first; `?` marks an unknown value. Allocates. */
    fun dump(): String = buildString {
        append("t_ms event")
        Field.entries.forEach { append(' ').append(it.name.lowercase()) }
        append('\n')
        for (i in 0 until size) {
            append(elapsedNsAt(i) / NS_PER_MS).append(' ').append(eventAt(i).name.lowercase())
            Field.entries.forEach { field ->
                val v = valueAt(i, field)
                append(' ').append(if (v == UNKNOWN) "?" else v.toString())
            }
            append('\n')
        }
    }

    /** Hands [dump] to the sink, if any (debug builds log it when playback is released). */
    fun publish() {
        sink?.invoke(dump())
    }

    private fun slotOf(index: Int): Int {
        require(index in 0 until size) { "index $index outside 0 until $size" }
        val oldest = if (recorded > capacity) recorded % capacity else 0L
        return ((oldest + index) % capacity).toInt()
    }

    companion object {
        /** Marks a value that is not available, distinct from a real zero. */
        const val UNKNOWN = Long.MIN_VALUE
        const val DEFAULT_CAPACITY = 600
        const val DEFAULT_INTERVAL_NS = 1_000_000_000L
        const val FLAG_ENABLED = 1L
        const val FLAG_OVERLOAD_MUTE = 2L
        const val FLAG_STALL_MUTE = 4L
        const val FLAG_FALLBACK_MODEL = 8L
        private const val NS_PER_MS = 1_000_000L
        private const val PERMILLE = 1000f
        private const val P50 = 0.5
        private const val P95 = 0.95
        private const val P99 = 0.99
    }
}

/**
 * Processing time as a fraction of the audio duration it covered (real-time factor), in fixed
 * power-of-two buckets so a worker thread can record without sorting or allocating. A factor at or
 * above 1000 permille means the engine is slower than playback.
 */
class RealTimeFactorHistogram {
    private val counts = AtomicLongArray(BUCKETS)

    /** Records one call that took [processingNs] for [frames] at [sampleRate] played at [speed]. */
    fun recordMedia(processingNs: Long, frames: Int, sampleRate: Int, speed: Float) {
        if (sampleRate > 0 && speed > 0f) {
            record(processingNs, (frames * NS_PER_SECOND / (sampleRate * speed)).toLong())
        }
    }

    /** Records one call that took [processingNs] for [audioNs] of media at effective speed. */
    fun record(processingNs: Long, audioNs: Long) {
        if (audioNs <= 0L) return
        val permille = processingNs.coerceAtLeast(0L) * PERMILLE / audioNs
        var bucket = 0
        while (bucket < BUCKETS - 1 && permille >= upperPermille(bucket)) bucket++
        counts.incrementAndGet(bucket)
    }

    /**
     * The upper bound, in permille, of the bucket holding quantile [q]; [SyncTrace.UNKNOWN] when
     * nothing was recorded, and [Long.MAX_VALUE] for the open top bucket.
     */
    fun quantilePermille(q: Double): Long {
        var total = 0L
        for (i in 0 until BUCKETS) total += counts.get(i)
        if (total == 0L) return SyncTrace.UNKNOWN
        val rank = kotlin.math.ceil(q * total).toLong().coerceIn(1L, total)
        var seen = counts.get(0)
        var bucket = 0
        while (seen < rank && bucket < BUCKETS - 1) seen += counts.get(++bucket)
        return if (bucket == BUCKETS - 1) Long.MAX_VALUE else upperPermille(bucket)
    }

    fun clear() {
        for (i in 0 until BUCKETS) counts.set(i, 0L)
    }

    private companion object {
        /** Buckets below 1, 2, 4 … 2048 permille, then everything at or above 2.048. */
        const val BUCKETS = 13
        const val PERMILLE = 1000L
        const val NS_PER_SECOND = 1e9

        fun upperPermille(bucket: Int): Long = 1L shl bucket
    }
}
