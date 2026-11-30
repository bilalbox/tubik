package com.github.libretube.shared.ui.browse

import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** Runs [request], which may block: Android doesn't let the main thread wait for the network. */
internal suspend fun <T> online(
    dispatcher: CoroutineDispatcher = Dispatchers.IO,
    request: suspend () -> T,
): T = withContext(dispatcher) { request() }
