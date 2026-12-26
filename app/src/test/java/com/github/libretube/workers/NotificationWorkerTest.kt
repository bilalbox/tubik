package com.github.libretube.workers

import android.app.Application
import android.content.Context
import com.github.libretube.constants.PreferenceKeys
import com.github.libretube.helpers.PreferenceHelper
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class)
class NotificationWorkerTest {
    private lateinit var context: Context

    @Before
    fun setUp() {
        context = RuntimeEnvironment.getApplication()
        PreferenceHelper.initialize(context)
        PreferenceHelper.remove(PreferenceKeys.DATA_SAVER_MODE)
    }

    @Test
    fun `shouldDownloadNotificationImage reads string DATA_SAVER_MODE without ClassCastException`() {
        assertTrue(shouldDownloadNotificationImage(context))

        PreferenceHelper.putString(PreferenceKeys.DATA_SAVER_MODE, "disabled")
        assertTrue(shouldDownloadNotificationImage(context))

        PreferenceHelper.putString(PreferenceKeys.DATA_SAVER_MODE, "enabled")
        assertFalse(shouldDownloadNotificationImage(context))
    }
}
