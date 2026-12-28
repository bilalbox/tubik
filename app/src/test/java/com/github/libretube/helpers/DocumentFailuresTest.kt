package com.github.libretube.helpers

import android.content.Context
import android.net.Uri
import com.github.libretube.R
import com.github.libretube.enums.ImportFormat
import java.io.ByteArrayInputStream
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.shadows.ShadowLooper
import org.robolectric.shadows.ShadowToast

/** Bad documents are reported to the user; none of these calls may throw or claim success. */
@RunWith(RobolectricTestRunner::class)
class DocumentFailuresTest {
    private val context: Context = RuntimeEnvironment.getApplication()
    private val uri = Uri.parse("content://test/document.json")

    @Before
    fun setUp() {
        PreferenceHelper.initialize(context)
        ShadowToast.reset()
    }

    @Test
    fun `restoring a file that is not a backup is reported`() {
        provide(ByteArrayInputStream("not a backup".toByteArray()))
        var restored = true
        await { restored = BackupHelper.restoreAdvancedBackup(context, uri) }
        assertFalse(restored)
        assertNotNull(ShadowToast.getTextOfLatestToast())
    }

    @Test
    fun `restoring a file that can't be read is reported`() {
        provide(brokenInput)
        var restored = true
        await { restored = BackupHelper.restoreAdvancedBackup(context, uri) }
        assertFalse(restored)
        assertEquals("card removed", ShadowToast.getTextOfLatestToast())
    }

    @Test
    fun `imports report a file that can't be read`() {
        val imports: List<suspend () -> Unit> =
            listOf(
                { ImportHelper.importSubscriptions(context, uri, ImportFormat.NEWPIPE) },
                { ImportHelper.importPlaylists(context, uri, ImportFormat.PIPED) },
                { ImportHelper.importWatchHistory(context, uri, ImportFormat.YOUTUBEJSON) },
            )
        for (import in imports) {
            ShadowToast.reset()
            provide(brokenInput)
            await { import() }
            assertEquals("card removed", ShadowToast.getTextOfLatestToast())
        }
    }

    @Test
    fun `an export that can't be written does not claim success`() {
        shadowOf(context.contentResolver)
            .registerOutputStream(
                uri,
                object : OutputStream() {
                    override fun write(b: Int) = throw IOException("disk full")
                },
            )
        await { ImportHelper.exportPlaylists(context, uri, ImportFormat.PIPED, emptyList()) }
        assertNotNull(ShadowToast.getTextOfLatestToast())
        assertNotEquals(
            context.getString(R.string.exportsuccess),
            ShadowToast.getTextOfLatestToast(),
        )
    }

    private val brokenInput
        get() =
            object : InputStream() {
                override fun read(): Int = throw IOException("card removed")
            }

    private fun provide(input: InputStream) =
        shadowOf(context.contentResolver).registerInputStream(uri, input)

    /** Runs [block] like the app does, off the main thread, which has to show the toasts. */
    private fun await(block: suspend () -> Unit) {
        var failure: Throwable? = null
        val job =
            CoroutineScope(Dispatchers.IO).launch {
                failure = runCatching { block() }.exceptionOrNull()
            }
        val deadline = System.currentTimeMillis() + 10_000
        while (!job.isCompleted && System.currentTimeMillis() < deadline) {
            ShadowLooper.idleMainLooper()
            Thread.sleep(5)
        }
        ShadowLooper.idleMainLooper()
        assertEquals(null, failure)
    }
}
