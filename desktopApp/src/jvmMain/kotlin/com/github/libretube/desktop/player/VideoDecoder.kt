package com.github.libretube.desktop.player

import java.util.concurrent.ArrayBlockingQueue
import org.jetbrains.skia.Bitmap
import org.jetbrains.skia.ColorAlphaType
import org.jetbrains.skia.ColorType
import org.jetbrains.skia.ImageInfo

/**
 * A decoded BGRA picture waiting for its presentation time. Slots are pooled so the decoder never
 * allocates an 8 MB buffer per frame.
 */
class VideoFrameSlot
internal constructor(
    val bitmap: Bitmap,
    val bytes: ByteArray,
    var ptsUs: Long = 0,
)

/** Result of [VideoDecoder.pickDue]: the newest due frame and how many earlier ones it replaced. */
data class DueVideoFrame(val slot: VideoFrameSlot, val lateDropped: Int)

/**
 * Bounded frame pool and "newest due frame" picker from the playback spike.
 *
 * The decode thread [takeFree]s a slot, fills [VideoFrameSlot.bytes] / [VideoFrameSlot.ptsUs], then
 * [offerReady]. Presentation calls [pickDue] with the audio clock; late frames are recycled and
 * counted in [dropped]. After drawing, [recycle] the previous on-screen slot.
 */
class VideoDecoder(
    val width: Int,
    val height: Int,
    capacity: Int = DEFAULT_CAPACITY,
) {
    private val info = ImageInfo(width, height, ColorType.BGRA_8888, ColorAlphaType.OPAQUE)
    private val free = ArrayBlockingQueue<VideoFrameSlot>(capacity)
    private val ready = ArrayBlockingQueue<VideoFrameSlot>(capacity)
    private val pool: List<VideoFrameSlot>

    @Volatile
    var shown = 0
        private set

    @Volatile
    var dropped = 0
        private set

    @Volatile
    var uploadNs = 0L
        private set

    init {
        require(width > 0 && height > 0) { "frame size must be positive" }
        require(capacity > 0) { "capacity must be positive" }
        val rowBytes = width * BYTES_PER_PIXEL
        pool =
            List(capacity) {
                VideoFrameSlot(
                    bitmap = Bitmap().apply { allocPixels(info) },
                    bytes = ByteArray(height * rowBytes),
                )
            }
        pool.forEach { free.put(it) }
    }

    /** The fixed set of slots; identity checks verify the picker never allocates new ones. */
    fun pooledSlots(): Set<VideoFrameSlot> = pool.toSet()

    /** Blocks until a free slot is available for the decoder thread. */
    fun takeFree(): VideoFrameSlot = free.take()

    /** Queues a filled slot for presentation. */
    fun offerReady(slot: VideoFrameSlot) {
        require(slot in pool) { "unknown slot" }
        ready.put(slot)
    }

    /**
     * Newest ready frame with `ptsUs <= clockUs`. Earlier due frames it replaces return to the free
     * pool and increment [dropped]. Null when nothing is due yet.
     */
    fun pickDue(clockUs: Long): DueVideoFrame? {
        var next: VideoFrameSlot? = null
        var late = 0
        while (ready.peek().let { it != null && it.ptsUs <= clockUs }) {
            val head = ready.poll() ?: break
            next?.let {
                late++
                dropped++
                free.put(it)
            }
            next = head
        }
        val chosen = next ?: return null
        return DueVideoFrame(chosen, late)
    }

    /** Uploads BGRA bytes into the Skia bitmap; call on the presentation thread before draw. */
    fun installPixels(slot: VideoFrameSlot) {
        val t = System.nanoTime()
        slot.bitmap.installPixels(info, slot.bytes, width * BYTES_PER_PIXEL)
        uploadNs += System.nanoTime() - t
        shown++
    }

    /** Returns a previously on-screen slot to the free pool. */
    fun recycle(slot: VideoFrameSlot) {
        require(slot in pool) { "unknown slot" }
        free.put(slot)
    }

    /** How many slots wait for presentation. */
    fun readyCount(): Int = ready.size

    /** How many slots the decoder may fill. */
    fun freeCount(): Int = free.size

    companion object {
        const val DEFAULT_CAPACITY = 4
        const val BYTES_PER_PIXEL = 4
    }
}
