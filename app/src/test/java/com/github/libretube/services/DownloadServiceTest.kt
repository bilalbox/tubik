package com.github.libretube.services

import android.app.Service
import android.content.Intent
import com.github.libretube.api.MediaServiceRepository
import com.github.libretube.constants.IntentData
import com.github.libretube.helpers.PreferenceHelper
import com.github.libretube.parcelable.DownloadData
import java.io.IOException
import java.lang.reflect.Proxy
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.shadows.ShadowLooper

@RunWith(RobolectricTestRunner::class)
class DownloadServiceTest {
    @Before
    fun setUp() {
        PreferenceHelper.initialize(RuntimeEnvironment.getApplication())
        val offline =
            Proxy.newProxyInstance(
                javaClass.classLoader,
                arrayOf(MediaServiceRepository::class.java),
            ) { _, _, _ ->
                throw IOException("offline")
            } as MediaServiceRepository
        MediaServiceRepository.resetForTesting(offline)
    }

    @After
    fun tearDown() {
        MediaServiceRepository.resetForTesting()
    }

    @Test
    fun `a request whose video can't be loaded stops the service`() {
        val controller = Robolectric.buildService(DownloadService::class.java).create()
        val service = controller.get()
        val request =
            Intent()
                .putExtra(
                    IntentData.downloadData,
                    DownloadData("v1", null, null, null, null, null, null),
                )

        assertEquals(Service.START_NOT_STICKY, service.onStartCommand(request, 0, 1))

        val deadline = System.currentTimeMillis() + 10_000
        while (!shadowOf(service).isStoppedBySelf && System.currentTimeMillis() < deadline) {
            ShadowLooper.idleMainLooper()
            Thread.sleep(10)
        }
        assertTrue(shadowOf(service).isStoppedBySelf)
        controller.destroy()
    }
}
