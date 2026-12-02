package com.github.libretube.helpers

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Intent
import android.os.Looper
import android.view.ContextThemeWrapper
import androidx.fragment.app.FragmentActivity
import com.github.libretube.util.AccessControl
import com.github.libretube.util.InMemoryAccessControlStorage
import com.github.libretube.util.PinPromptAdapter
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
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
                "https://a.example",
                forceDefaultOpen = true,
                accessControl = noPin,
                prompt = PinPromptAdapter { _, _ -> error("prompt") },
            )
            assertNull(shadowOf(activity).nextStartedActivity)
        }
    }

    /** @return whether other apps were offered */
    private fun share(access: AccessControl, prompt: PinPromptAdapter): Boolean {
        IntentHelper.share(activity, Intent(Intent.ACTION_SEND), null, access, prompt)
        shadowOf(Looper.getMainLooper()).idle()
        return shadowOf(activity).nextStartedActivity?.action == Intent.ACTION_CHOOSER
    }

    @Test
    fun `sharing needs the Parent PIN while the Allowlist is on`() {
        val unexpected = PinPromptAdapter { _, _ -> error("prompt") }
        assertFalse(share(accessControl, PinPromptAdapter { _, onCancelled -> onCancelled() }))
        assertTrue(share(accessControl, PinPromptAdapter { onVerified, _ -> onVerified() }))
        val noPin = AccessControl(InMemoryAccessControlStorage(allowlistEnabled = true))
        assertFalse(share(noPin, unexpected))
        storage.allowlistEnabled = false
        assertTrue(share(accessControl, unexpected))
    }

    @Test
    fun `nothing is prepared for sharing without the Parent PIN`() {
        var prepared = false
        IntentHelper.share(
            activity,
            Intent(Intent.ACTION_SEND),
            accessControl = accessControl,
            prompt = PinPromptAdapter { _, onCancelled -> onCancelled() },
        ) {
            prepared = true
        }
        shadowOf(Looper.getMainLooper()).idle()
        assertFalse(prepared)
    }

    @Test
    fun `everything that is shared goes through the same check`() {
        val choosers =
            File("src/main/java").walk().filter {
                it.extension == "kt" && "createChooser(" in it.readText()
            }
        assertEquals(listOf("IntentHelper.kt"), choosers.map { it.name }.toList())
    }

    @Test
    fun `copying a link needs the Parent PIN while the Allowlist is on`() {
        val clipboard = activity.getSystemService(ClipboardManager::class.java)
        fun copy(access: AccessControl, prompt: PinPromptAdapter): Boolean {
            clipboard.setPrimaryClip(ClipData.newPlainText("", "before"))
            IntentHelper.copyLink(activity, "https://a.example", access, prompt)
            return clipboard.primaryClip!!.getItemAt(0).text == "https://a.example"
        }
        val unexpected = PinPromptAdapter { _, _ -> error("prompt") }
        assertFalse(copy(accessControl, PinPromptAdapter { _, onCancelled -> onCancelled() }))
        assertTrue(copy(accessControl, PinPromptAdapter { onVerified, _ -> onVerified() }))
        val noPin = AccessControl(InMemoryAccessControlStorage(allowlistEnabled = true))
        assertFalse(copy(noPin, unexpected))
        storage.allowlistEnabled = false
        assertTrue(copy(accessControl, unexpected))
    }

    @Test
    fun `the share dialog copies and sends only through the check`() {
        listOf("ui/dialogs/Sharing.kt", "ui/base/MediaDialogs.kt").forEach { path ->
            val source = File("src/main/java/com/github/libretube/$path").readText()
            listOf("ClipboardHelper", "ClipboardManager", "startActivity").forEach {
                assertFalse("$it in $path", it in source)
            }
            assertTrue(path, "Sharing" in source || "IntentHelper" in source)
        }
    }
}
