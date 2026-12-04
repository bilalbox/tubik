package com.github.libretube.desktop

import com.github.libretube.api.MediaServiceRepository
import com.github.libretube.api.SubscriptionHelper
import com.github.libretube.api.obj.ContentItem
import com.github.libretube.api.obj.StreamItem
import com.github.libretube.extensions.toID
import com.github.libretube.repo.FeedRefresh
import com.github.libretube.repo.UserDataRepository
import com.github.libretube.shared.ui.search.SearchFilter
import com.github.libretube.shared.ui.search.SearchSource
import com.github.libretube.util.AccessControl
import com.github.libretube.util.SettingsAccessControlStorage
import java.nio.file.Files
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Test

/**
 * Live YouTube smoke for plan 031: feed for an allowed channel, and search under the Allowlist.
 * Skips when the network is unreachable.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class DesktopNetworkSmokeTest {
    private val dir = Files.createTempDirectory("tubik-desktop-smoke")
    private val main = UnconfinedTestDispatcher()

    @Before
    fun setUp() {
        Dispatchers.setMain(main)
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
        MediaServiceRepository.resetForTesting()
        dir.toFile().deleteRecursively()
    }

    @Test
    fun `feed loads for an allowed channel and search hides others when Allowlist is on`() =
        runBlocking {
            DesktopBootstrap(DesktopPaths(dir)).install()
            val probe = runCatching {
                MediaServiceRepository.instance.getSearchResults(
                    "Sesame Street",
                    "channels",
                )
            }
            assumeTrue(
                "YouTube unreachable: ${probe.exceptionOrNull()?.message}",
                probe.isSuccess,
            )

            val sesame =
                MediaServiceRepository.instance
                    .getSearchResults("Sesame Street", "channels")
                    .items
                    .first { it.type == StreamItem.TYPE_CHANNEL }
            val channelId = sesame.url.toID()

            SubscriptionHelper.subscribe(
                channelId,
                sesame.name ?: "Sesame Street",
                sesame.thumbnail,
                sesame.verified == true,
            )

            val feed = SubscriptionHelper.getFeed(FeedRefresh.All)
            assumeTrue(
                "YouTube returned no feed items for the subscribed channel",
                feed.isNotEmpty(),
            )
            assertTrue(feed.all { it.uploaderUrl?.toID() == channelId })

            // Fetch before turning the Allowlist on — the repository itself also filters.
            val page =
                MediaServiceRepository.instance.getSearchResults("music", SearchFilter.VIDEOS.key)
            val foreignUnfiltered = page.items.filter { isForeignStream(it, channelId) }
            assumeTrue(
                "search returned no foreign videos to filter",
                foreignUnfiltered.isNotEmpty(),
            )

            SettingsAccessControlStorage().allowlistEnabled = true
            val access = AccessControl(SettingsAccessControlStorage())
            assertTrue(access.policy.allowlistEnabled)
            val source =
                SearchSource(
                    { MediaServiceRepository.instance },
                    UserDataRepository.instance,
                    access,
                    areDownloaded = { ids -> ids.map { false } },
                )
            val filtered = source.allowed(page.items)
            assertFalse(
                "Allowlist must drop non-subscribed channels from search",
                filtered.any { isForeignStream(it, channelId) },
            )
            filtered
                .filter { it.type == StreamItem.TYPE_STREAM }
                .forEach {
                    assertTrue(it.uploaderUrl?.toID() == channelId)
                }
        }

    private fun isForeignStream(item: ContentItem, allowedChannelId: String): Boolean =
        item.type == StreamItem.TYPE_STREAM && item.uploaderUrl?.toID() != allowedChannelId
}
