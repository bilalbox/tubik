package com.github.libretube.ui.extensions

import android.view.View
import com.github.libretube.R
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Loads a value in the background and shows it in this (recycled) view. Only the latest call
 * counts: it cancels the previous one, so a slow result never ends up in a row that shows another
 * video.
 *
 * Call it on the main thread. It isn't cancelled when the view is detached, because RecyclerView
 * re-attaches cached rows without binding them again; use [cancelBindAsync] when recycling.
 */
fun <T> View.bindAsync(
    dispatcher: CoroutineDispatcher = Dispatchers.IO,
    load: suspend () -> T,
    show: (T) -> Unit,
) {
    cancelBindAsync()
    val job = MainScope().launch { show(withContext(dispatcher) { load() }) }
    setTag(R.id.async_bind_job, job)
}

fun View.cancelBindAsync() {
    (getTag(R.id.async_bind_job) as? Job)?.cancel()
    setTag(R.id.async_bind_job, null)
}
