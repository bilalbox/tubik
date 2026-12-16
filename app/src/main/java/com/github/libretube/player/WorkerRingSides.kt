package com.github.libretube.player

import java.util.concurrent.atomic.AtomicLong
import java.util.concurrent.atomic.AtomicReference
import java.util.concurrent.locks.LockSupport

/**
 * The worker's side of the input ring: it releases slots, counts them as progress and wakes a
 * producer waiting for room. A stall is no progress while the producer waits.
 */
internal class InputProgress(private val inputRing: SpscPcmRingBuffer) {
    val count = AtomicLong(0L)
    private val waiter = AtomicReference<Thread?>(null)

    /** Releases the head slot after processing it. */
    fun commit() {
        inputRing.commitReadSlot()
        released()
    }

    /** Drops a stale head slot (an older generation). */
    fun discard() {
        inputRing.discardOne()
        released()
    }

    fun wake() = LockSupport.unpark(waiter.get())

    /** Parks the producer for at most [timeoutNs] until a slot is free. */
    fun awaitSpace(timeoutNs: Long) {
        if (inputRing.size < inputRing.capacity || timeoutNs <= 0L) return
        val current = Thread.currentThread()
        waiter.set(current)
        try {
            if (inputRing.size >= inputRing.capacity) LockSupport.parkNanos(timeoutNs)
        } finally {
            waiter.compareAndSet(current, null)
        }
    }

    private fun released() {
        count.incrementAndGet()
        wake()
    }
}
