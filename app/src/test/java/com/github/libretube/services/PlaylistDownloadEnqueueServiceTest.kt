package com.github.libretube.services

import android.app.Service
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf

@RunWith(RobolectricTestRunner::class)
class PlaylistDownloadEnqueueServiceTest {
    @Test
    fun `a restart without an intent stops the service`() {
        val service = Robolectric.buildService(PlaylistDownloadEnqueueService::class.java).get()
        assertEquals(Service.START_NOT_STICKY, service.onStartCommand(null, 0, 1))
        assertTrue(shadowOf(service).isStoppedBySelf)
    }
}
