package com.github.libretube.ui.compose

import android.app.Activity
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import androidx.appcompat.app.AppCompatActivity
import com.github.libretube.R
import com.github.libretube.data.backup.BackupSection
import com.github.libretube.enums.ImportFormat
import com.github.libretube.helpers.PreferenceHelper
import com.github.libretube.shared.ui.settings.BackupAction
import com.github.libretube.shared.ui.settings.BackupRequest
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.android.controller.ActivityController

@RunWith(RobolectricTestRunner::class)
class BackupActionsTest {
    class PickerActivity : AppCompatActivity() {
        internal lateinit var actions: BackupActions

        override fun onCreate(savedInstanceState: Bundle?) {
            setTheme(R.style.Theme_Red)
            super.onCreate(savedInstanceState)
            actions = BackupActions(this) { _, _, sections -> written.put(Written(sections)) }
        }
    }

    class Written(val sections: Set<BackupSection>?)

    @Before
    fun setUp() {
        written.clear()
        PreferenceHelper.initialize(RuntimeEnvironment.getApplication())
    }

    private fun start(state: Bundle? = null): ActivityController<PickerActivity> =
        Robolectric.buildActivity(PickerActivity::class.java).create(state).start().resume()

    /** Opens the picker for [request], then recreates the app as if it was killed meanwhile. */
    private fun killedDuring(
        request: BackupRequest,
        loseChoices: Boolean = false,
    ): Pair<PickerActivity, Int> {
        val first = start()
        first.get().actions.run(request)
        val requestCode = shadowOf(first.get()).nextStartedActivityForResult.requestCode
        val state = Bundle()
        first.pause().stop().saveInstanceState(state).destroy()
        if (loseChoices) {
            val registry = "androidx.lifecycle.BundlableSavedStateRegistry.key"
            checkNotNull(state.getBundle(registry)).remove("backup_actions")
        }
        return start(state).get() to requestCode
    }

    private fun pick(activity: PickerActivity, requestCode: Int): Written {
        val result = Intent().setData(Uri.parse("content://test/backup.json"))
        activity.activityResultRegistry.dispatchResult(requestCode, Activity.RESULT_OK, result)
        return checkNotNull(written.poll(10, TimeUnit.SECONDS)) { "No backup was written" }
    }

    @Test
    fun `a backup keeps its sections when Android kills the app during the picker`() {
        val sections = setOf(BackupSection.PREFERENCES, BackupSection.SERIES)
        val (activity, code) = killedDuring(BackupRequest(BackupAction.BACKUP, sections = sections))
        assertEquals(sections, pick(activity, code).sections)
    }

    @Test
    fun `the chosen format survives Android killing the app during the picker`() {
        val request = BackupRequest(BackupAction.EXPORT_PLAYLISTS, format = ImportFormat.FREETUBE)
        assertEquals(ImportFormat.FREETUBE, killedDuring(request).first.actions.format)
    }

    @Test
    fun `a lost selection is reported as lost, not as an empty backup`() {
        val request = BackupRequest(BackupAction.BACKUP, sections = setOf(BackupSection.SERIES))
        val (activity, code) = killedDuring(request, loseChoices = true)
        assertNull(pick(activity, code).sections)
    }

    private companion object {
        val written = LinkedBlockingQueue<Written>()
    }
}
