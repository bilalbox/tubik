package com.github.libretube.ui.extensions

import android.os.Looper
import android.view.View
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf

@RunWith(RobolectricTestRunner::class)
class BindAsyncTest {
    private val view = View(RuntimeEnvironment.getApplication())
    private val shown = mutableListOf<String>()

    private fun bind(result: CompletableDeferred<String>) =
        view.bindAsync(Dispatchers.Unconfined, { result.await() }) { shown += it }

    private fun idle() = shadowOf(Looper.getMainLooper()).idle()

    @Test
    fun `a slow result for the previous video is dropped`() {
        val first = CompletableDeferred<String>()
        val second = CompletableDeferred<String>()
        bind(first)
        idle()
        bind(second)
        idle()
        second.complete("second")
        first.complete("first")
        idle()
        assertEquals(listOf("second"), shown)
    }

    @Test
    fun `a result that already arrived but isn't shown yet is dropped too`() {
        val first = CompletableDeferred<String>()
        bind(first)
        idle()
        first.complete("first")
        bind(CompletableDeferred("second"))
        idle()
        assertEquals(listOf("second"), shown)
    }

    @Test
    fun `recycling drops the result`() {
        val first = CompletableDeferred<String>()
        bind(first)
        idle()
        view.cancelBindAsync()
        first.complete("first")
        idle()
        assertEquals(emptyList<String>(), shown)
    }

    @Test
    fun `a synchronous progress cancels the pending one`() {
        val first = CompletableDeferred<String>()
        bind(first)
        idle()
        view.setWatchProgressLength(null as Long?, 10L)
        first.complete("first")
        idle()
        assertEquals(emptyList<String>(), shown)
    }
}
