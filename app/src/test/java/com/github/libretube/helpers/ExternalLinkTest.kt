package com.github.libretube.helpers

import android.view.ContextThemeWrapper
import androidx.fragment.app.FragmentActivity
import com.github.libretube.util.AccessControl
import com.github.libretube.util.InMemoryAccessControlStorage
import com.github.libretube.util.PinPromptAdapter
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf

@RunWith(RobolectricTestRunner::class)
class ExternalLinkTest {
    private val activity = Robolectric.buildActivity(FragmentActivity::class.java).setup().get()
    private val storage = InMemoryAccessControlStorage(allowlistEnabled = true)
    private val accessControl = AccessControl(storage).apply { setPin("1234") }

    /** @return the link that was opened */
    private fun open(prompt: PinPromptAdapter): String? {
        IntentHelper.openLinkFromHref(
            activity,
            activity.supportFragmentManager,
            "https://a.example",
            forceDefaultOpen = true,
            accessControl = accessControl,
            prompt = prompt,
        )
        return shadowOf(activity).nextStartedActivity?.dataString
    }

    @Test
    fun `a link isn't opened when the Parent PIN is cancelled`() =
        assertNull(open(PinPromptAdapter { _, onCancelled -> onCancelled() }))

    @Test
    fun `a link is opened with the Parent PIN`() =
        assertEquals(
            "https://a.example",
            open(PinPromptAdapter { onVerified, _ -> onVerified() }),
        )

    @Test
    fun `a link is opened without the Allowlist`() {
        storage.allowlistEnabled = false
        assertEquals("https://a.example", open(PinPromptAdapter { _, _ -> error("prompt") }))
    }

    @Test
    fun `a link is blocked while there is no Parent PIN, wherever it is`() {
        val noPin = AccessControl(InMemoryAccessControlStorage(allowlistEnabled = true))
        val wrapped = ContextThemeWrapper(activity, 0)
        for (context in listOf(activity, wrapped, activity.applicationContext)) {
            IntentHelper.openLinkFromHref(
                context,
                activity.supportFragmentManager,
                "https://a.example",
                forceDefaultOpen = true,
                accessControl = noPin,
                prompt = PinPromptAdapter { _, _ -> error("prompt") },
            )
            assertNull(shadowOf(activity).nextStartedActivity)
        }
    }
}
