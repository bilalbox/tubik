package com.github.libretube.shared.ui.browse

import com.github.libretube.api.AllowlistMediaServiceRepository
import com.github.libretube.api.MediaServiceRepository
import com.github.libretube.api.obj.StreamItem
import java.lang.reflect.Proxy
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.job
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout

/** YouTube without any filtering, and the app's filtering repository on top of it. */
class FakeYouTube(fixture: BrowseFixture) {
    val requests = mutableListOf<String>()
    val threads = mutableSetOf<Thread>()
    val answers = mutableMapOf<String, Any>()

    private val unfiltered =
        Proxy.newProxyInstance(
            MediaServiceRepository::class.java.classLoader,
            arrayOf(MediaServiceRepository::class.java),
        ) { _, method, args ->
            val request =
                (listOf(method.name) + args.orEmpty().filterIsInstance<String>()).joinToString(" ")
            requests += request
            threads += Thread.currentThread()
            checkNotNull(answers[request]) { "no answer to $request" }
        } as MediaServiceRepository

    val filtered: MediaServiceRepository =
        AllowlistMediaServiceRepository(unfiltered, fixture.accessControl)
}

fun until(condition: () -> Boolean) = runBlocking {
    withTimeout(5_000) { while (!condition()) delay(5) }
}

/** Waits for everything but [ongoing] jobs, which never end. */
fun CoroutineScope.settle(ongoing: Int = 0) = until {
    coroutineContext.job.children.count { it.isActive } <= ongoing
}

fun video(id: String, channel: String? = AllowedChannel, uploaded: Long = 0, duration: Long = 100) =
    StreamItem(
        url = id,
        type = StreamItem.TYPE_STREAM,
        title = "Title $id",
        thumbnail = "thumbnail $id",
        uploaderUrl = channel,
        uploaderName = "Uploader",
        uploaded = uploaded,
        duration = duration,
    )
