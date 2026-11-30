package com.github.libretube.ui.activities

import android.app.Activity
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import androidx.appcompat.app.AppCompatActivity
import com.github.libretube.R
import com.github.libretube.enums.ImportFormat
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.android.controller.ActivityController

@RunWith(RobolectricTestRunner::class)
class PlaylistExportPickerTest {
    class PickerActivity : AppCompatActivity() {
        internal val picker =
            PlaylistExportPicker(this) { _, format, playlistId ->
                exported.put(playlistId to format)
            }

        override fun onCreate(savedInstanceState: Bundle?) {
            setTheme(R.style.Theme_Red)
            super.onCreate(savedInstanceState)
        }
    }

    @Before fun setUp() = exported.clear()

    private fun start(state: Bundle? = null): ActivityController<PickerActivity> =
        Robolectric.buildActivity(PickerActivity::class.java).create(state).start().resume()

    private fun save(activity: ActivityController<PickerActivity>): Bundle =
        Bundle().also { activity.pause().stop().saveInstanceState(it) }

    private fun launch(activity: PickerActivity): Int {
        activity.picker.start("PL1", "Mine", ImportFormat.FREETUBE, false)
        return shadowOf(activity).nextStartedActivityForResult.requestCode
    }

    private fun pick(activity: PickerActivity, code: Int, seconds: Long = 10) =
        Intent().setData(Uri.parse("content://test/playlist")).let {
            activity.activityResultRegistry.dispatchResult(code, Activity.RESULT_OK, it)
            exported.poll(seconds, TimeUnit.SECONDS)
        }

    @Test
    fun `the choice survives being killed twice while the picker is open`() {
        val first = start()
        val code = launch(first.get())
        val second = start(save(first))
        val third = start(save(second))
        assertEquals("PL1" to ImportFormat.FREETUBE, pick(third.get(), code))
    }

    @Test
    fun `a result without a choice exports nothing`() {
        val activity = start().get()
        val code = launch(activity)
        assertEquals("PL1" to ImportFormat.FREETUBE, pick(activity, code))
        assertNull(pick(activity, code, seconds = 1))
    }

    private companion object {
        val exported = LinkedBlockingQueue<Pair<String, ImportFormat>>()
    }
}
