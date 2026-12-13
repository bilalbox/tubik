package com.github.libretube.desktop

import com.github.libretube.util.AccessControl
import com.github.libretube.util.InMemoryAccessControlStorage
import com.github.libretube.util.PinPromptAdapter
import java.net.URI
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class DesktopOutsideTest {
    @Test
    fun `openLink and showImage block unsafe URI schemes without authorizing or browsing`() {
        val notices = mutableListOf<String>()
        val browsed = mutableListOf<URI>()
        var authorizeCalls = 0
        val outside =
            DesktopOutside(
                onNotice = notices::add,
                authorizeExternal = { action ->
                    authorizeCalls++
                    action()
                },
                browse = browsed::add,
                writeClipboard = {},
            )

        val unsafeUrls =
            listOf(
                "file:///etc/passwd",
                "javascript:alert(1)",
                "mailto:test@example.com",
                "ftp://example.com/file.zip",
                "https:///missing-host",
                "not a valid url :::",
                "",
            )
        for (url in unsafeUrls) {
            outside.openLink(url)
        }
        outside.showImage("file:///tmp/image.png")

        assertEquals(unsafeUrls.size + 1, notices.size)
        assertTrue(notices.all { it == DesktopOutside.BLOCKED_UNSAFE_LINK })
        assertTrue(browsed.isEmpty())
        assertEquals(0, authorizeCalls)
    }

    @Test
    fun `openLink and copy route through authorizeExternal for safe web URLs`() {
        val notices = mutableListOf<String>()
        val browsed = mutableListOf<URI>()
        val copied = mutableListOf<String>()
        var allow = false
        val outside =
            DesktopOutside(
                onNotice = notices::add,
                authorizeExternal = { action -> if (allow) action() },
                browse = browsed::add,
                writeClipboard = copied::add,
            )

        outside.openLink("https://tubik.23p.dev")
        outside.showImage("http://example.com/pic.png")
        outside.copy("https://www.youtube.com/watch?v=abc")
        assertTrue(browsed.isEmpty())
        assertTrue(copied.isEmpty())

        allow = true
        outside.openLink("https://tubik.23p.dev")
        outside.showImage("http://example.com/pic.png")
        outside.copy("https://www.youtube.com/watch?v=abc")
        assertEquals(
            listOf(URI("https://tubik.23p.dev"), URI("http://example.com/pic.png")),
            browsed,
        )
        assertEquals(listOf("https://www.youtube.com/watch?v=abc"), copied)
        assertEquals(listOf("Copied"), notices)
    }

    @Test
    fun `externalLinkAuthorizer enforces Allowlist and Parent PIN policy`() {
        val notices = mutableListOf<String>()
        val browsed = mutableListOf<URI>()
        val storage = InMemoryAccessControlStorage(allowlistEnabled = true)
        val accessControl = AccessControl(storage)
        var pendingVerify: (() -> Unit)? = null
        var pendingCancel: (() -> Unit)? = null
        val prompt = PinPromptAdapter { onVerified, onCancelled ->
            pendingVerify = onVerified
            pendingCancel = onCancelled
        }
        val outside =
            DesktopOutside(
                onNotice = notices::add,
                authorizeExternal = externalLinkAuthorizer(accessControl, prompt, notices::add),
                browse = browsed::add,
                writeClipboard = {},
            )

        // Allowlist ON + no PIN set -> blocked without prompt.
        outside.openLink("https://tubik.23p.dev")
        assertTrue(browsed.isEmpty())
        assertEquals(listOf("Blocked while Allowlist is on"), notices)

        // Allowlist ON + PIN set -> prompts; cancelled does not open, verified opens.
        accessControl.setPin("1234")
        notices.clear()
        outside.openLink("https://tubik.23p.dev")
        assertTrue(browsed.isEmpty())
        pendingCancel?.invoke()
        assertTrue(browsed.isEmpty())

        outside.openLink("https://tubik.23p.dev")
        pendingVerify?.invoke()
        assertEquals(listOf(URI("https://tubik.23p.dev")), browsed)

        // Allowlist OFF -> opens immediately without prompt.
        storage.allowlistEnabled = false
        pendingVerify = null
        outside.openLink("https://example.com")
        assertEquals(listOf(URI("https://tubik.23p.dev"), URI("https://example.com")), browsed)
    }
}
