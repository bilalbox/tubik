package com.github.libretube.downloads

/** In-memory queue states for concurrent download slots. */
class DownloadQueueTracker {
    enum class State {
        QUEUED,
        RUNNING,
        PAUSED,
        FAILED,
    }

    private val states = LinkedHashMap<Int, State>()

    @Synchronized
    fun enqueue(id: Int) {
        if (states[id] == State.RUNNING) return
        states[id] = State.QUEUED
    }

    @Synchronized
    fun markRunning(id: Int) {
        states[id] = State.RUNNING
    }

    @Synchronized
    fun markPaused(id: Int) {
        states[id] = State.PAUSED
    }

    @Synchronized
    fun markFailed(id: Int) {
        states[id] = State.FAILED
    }

    @Synchronized
    fun remove(id: Int) {
        states.remove(id)
    }

    @Synchronized fun stateOf(id: Int): State? = states[id]

    @Synchronized fun isRunning(id: Int): Boolean = states[id] == State.RUNNING

    @Synchronized fun activeCount(): Int = states.values.count { it == State.RUNNING }

    @Synchronized
    fun nextQueuedId(): Int? = states.entries.firstOrNull { it.value == State.QUEUED }?.key

    @Synchronized
    fun clear() {
        states.clear()
    }
}
