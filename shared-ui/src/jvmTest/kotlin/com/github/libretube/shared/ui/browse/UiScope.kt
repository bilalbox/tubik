package com.github.libretube.shared.ui.browse

import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.launch

/** Has one thread, like the main thread of the app: nothing overtakes what was started before. */
fun uiScope(job: Job = SupervisorJob()): CoroutineScope {
    val thread = Executors.newSingleThreadExecutor { Thread(it).apply { isDaemon = true } }
    return CoroutineScope(job + thread.asCoroutineDispatcher())
}

/**
 * Runs [action] while nothing that it starts in this [uiScope] can go on, e.g. to see what is shown
 * before it is loaded again.
 */
fun CoroutineScope.whileHeld(action: () -> Unit) {
    val latch = CountDownLatch(1)
    launch { latch.await() }
    try {
        action()
    } finally {
        latch.countDown()
    }
}
