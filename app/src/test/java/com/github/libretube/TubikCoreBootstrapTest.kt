package com.github.libretube

import android.app.Application
import com.github.libretube.api.AllowlistMediaServiceRepository
import com.github.libretube.api.MediaServiceRepository
import org.junit.After
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class)
class TubikCoreBootstrapTest {
    @Before @After fun resetRepository() = MediaServiceRepository.resetForTesting()

    @Test
    fun `bootstrap installs the Allowlist repository`() {
        TubikCoreBootstrap.initialize(RuntimeEnvironment.getApplication())

        assertTrue(MediaServiceRepository.instance is AllowlistMediaServiceRepository)
    }
}
