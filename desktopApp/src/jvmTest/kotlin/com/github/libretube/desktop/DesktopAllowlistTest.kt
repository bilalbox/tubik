package com.github.libretube.desktop

import com.github.libretube.api.obj.ContentItem
import com.github.libretube.api.obj.StreamItem
import com.github.libretube.repo.UserDataRepository
import com.github.libretube.shared.ui.search.SearchSource
import com.github.libretube.util.AccessControl
import com.github.libretube.util.InMemoryAccessControlStorage
import java.nio.file.Files
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * Desktop uses the same shared search filter as Android. Breaking [SearchSource.allowed] to pass
 * everything must fail this test (plan 031).
 */
class DesktopAllowlistTest {
    private val dir = Files.createTempDirectory("tubik-desktop-allowlist")

    @After
    fun tearDown() {
        dir.toFile().deleteRecursively()
    }

    @Test
    fun `search drops results from channels that are not allowed`() = runBlocking {
        DesktopBootstrap(DesktopPaths(dir)).install()
        val storage = InMemoryAccessControlStorage(allowlistEnabled = true)
        val access = AccessControl(storage, { setOf("UC_OK") })
        val source =
            SearchSource(
                { error("network unused") },
                UserDataRepository.instance,
                access,
                areDownloaded = { ids -> ids.map { false } },
            )
        val kept =
            source.allowed(
                listOf(
                    content("ok", "UC_OK"),
                    content("bad", "UC_BLOCKED"),
                ),
            )
        assertEquals(listOf("ok"), kept.map { it.url })
    }

    private fun content(id: String, channel: String) =
        ContentItem(
            url = id,
            type = StreamItem.TYPE_STREAM,
            thumbnail = "",
            title = id,
            uploaderUrl = "/channel/$channel",
        )
}
