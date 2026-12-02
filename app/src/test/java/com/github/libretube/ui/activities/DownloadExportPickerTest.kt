package com.github.libretube.ui.activities

import android.app.Activity
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import androidx.core.net.toUri
import com.github.libretube.R
import com.github.libretube.helpers.PreferenceHelper
import com.github.libretube.ui.base.BaseActivity
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf

private val exported = mutableListOf<Pair<String, Uri>>()

@RunWith(RobolectricTestRunner::class)
class DownloadExportPickerTest {
    class HostActivity : BaseActivity() {
        internal val picker = DownloadExportPicker(this) { id, uri -> exported += id to uri }

        override fun onCreate(savedInstanceState: Bundle?) {
            setTheme(R.style.Theme_Red)
            super.onCreate(savedInstanceState)
        }
    }

    @Before
    fun setUp() {
        PreferenceHelper.initialize(RuntimeEnvironment.getApplication())
        exported.clear()
    }

    private fun export(recreations: Int, result: Int): List<Pair<String, Uri>> {
        exported.clear()
        val controller = Robolectric.buildActivity(HostActivity::class.java).setup()
        controller.get().picker.start("video", "Title")
        val request = shadowOf(controller.get()).nextStartedActivityForResult
        repeat(recreations) { controller.recreate() }
        controller
            .get()
            .activityResultRegistry
            .dispatchResult(
                request.requestCode,
                result,
                Intent().setData("content://file".toUri()),
            )
        return exported.toList()
    }

    @Test
    fun `the video is exported, however often the activity is recreated meanwhile`() {
        val expected = listOf("video" to "content://file".toUri())
        repeat(3) { assertEquals(expected, exportOnce(it)) }
    }

    private fun exportOnce(recreations: Int) = export(recreations, Activity.RESULT_OK)

    @Test
    fun `nothing is exported without a file`() =
        assertEquals(emptyList<Pair<String, Uri>>(), export(0, Activity.RESULT_CANCELED))
}
