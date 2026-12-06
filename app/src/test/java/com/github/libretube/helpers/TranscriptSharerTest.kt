package com.github.libretube.helpers

import android.content.Intent
import android.net.Uri
import android.os.Looper
import androidx.fragment.app.FragmentActivity
import com.github.libretube.extensions.parcelableExtra
import com.github.libretube.util.AccessControl
import com.github.libretube.util.InMemoryAccessControlStorage
import com.github.libretube.util.PinPromptAdapter
import java.io.File
import kotlinx.coroutines.Dispatchers
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf

@RunWith(RobolectricTestRunner::class)
class TranscriptSharerTest {
    private val activity = Robolectric.buildActivity(FragmentActivity::class.java).setup().get()
    private val storage = InMemoryAccessControlStorage(allowlistEnabled = false)
    private val accessControl = AccessControl(storage).apply { setPin("1234") }

    @Test
    fun `normal transcript shares inline via EXTRA_TEXT`() {
        TranscriptSharer.share(
            context = activity,
            title = "Lecture 1",
            text = "Hello transcript",
            accessControl = accessControl,
            inlineMaxBytes = 1024,
            io = Dispatchers.Unconfined,
        )
        shadowOf(Looper.getMainLooper()).idle()

        val chooser = shadowOf(activity).nextStartedActivity
        assertEquals(Intent.ACTION_CHOOSER, chooser?.action)
        val target = chooser?.parcelableExtra<Intent>(Intent.EXTRA_INTENT)
        assertNotNull(target)
        assertEquals(Intent.ACTION_SEND, target?.action)
        assertEquals("text/plain", target?.type)
        assertEquals("Lecture 1", target?.getStringExtra(Intent.EXTRA_SUBJECT))
        assertEquals("Hello transcript", target?.getStringExtra(Intent.EXTRA_TEXT))
        assertNull(target?.parcelableExtra<Uri>(Intent.EXTRA_STREAM))
    }

    @Test
    fun `oversized transcript falls back to FileProvider EXTRA_STREAM`() {
        val largeText = "Line of transcript\n".repeat(120)
        TranscriptSharer.share(
            context = activity,
            title = "Long: Video/Title?",
            text = largeText,
            accessControl = accessControl,
            inlineMaxBytes = 64,
            io = Dispatchers.Unconfined,
        )
        shadowOf(Looper.getMainLooper()).idle()

        val chooser = shadowOf(activity).nextStartedActivity
        assertEquals(Intent.ACTION_CHOOSER, chooser?.action)
        val target = chooser?.parcelableExtra<Intent>(Intent.EXTRA_INTENT)
        assertNotNull(target)
        assertEquals("text/plain", target?.type)
        assertNull(target?.getStringExtra(Intent.EXTRA_TEXT))
        val streamUri = target?.parcelableExtra<Uri>(Intent.EXTRA_STREAM)
        assertNotNull(streamUri)
        assertEquals("content", streamUri?.scheme)
        assertTrue(
            (target?.flags ?: 0) and Intent.FLAG_GRANT_READ_URI_PERMISSION != 0,
        )

        val cacheDir = File(activity.applicationContext.cacheDir, "share_transcript")
        val txtFiles = cacheDir.listFiles()?.filter { it.extension == "txt" }.orEmpty()
        assertEquals(1, txtFiles.size)
        assertEquals(largeText, txtFiles.single().readText(Charsets.UTF_8))
    }

    @Test
    fun `parent PIN cancellation blocks sharing and writes no temp file`() {
        storage.allowlistEnabled = true
        val cacheDir = File(activity.applicationContext.cacheDir, "share_transcript")
        cacheDir.deleteRecursively()

        TranscriptSharer.share(
            context = activity,
            title = "Blocked",
            text = "Secret transcript",
            accessControl = accessControl,
            prompt = PinPromptAdapter { _, onCancelled -> onCancelled() },
            inlineMaxBytes = 4,
            io = Dispatchers.Unconfined,
        )
        shadowOf(Looper.getMainLooper()).idle()

        assertNull(shadowOf(activity).nextStartedActivity)
        assertFalse(cacheDir.exists())

        TranscriptSharer.share(
            context = activity,
            title = "Allowed",
            text = "Allowed transcript",
            accessControl = accessControl,
            prompt = PinPromptAdapter { onVerified, _ -> onVerified() },
            inlineMaxBytes = 1024,
            io = Dispatchers.Unconfined,
        )
        shadowOf(Looper.getMainLooper()).idle()

        assertEquals(Intent.ACTION_CHOOSER, shadowOf(activity).nextStartedActivity?.action)
    }
}
