package com.github.libretube.desktop

import com.github.libretube.api.obj.StreamItem
import com.github.libretube.constants.PreferenceKeys
import com.github.libretube.data.settings.InMemorySettingsStore
import com.github.libretube.domain.feed.FeedNotificationChecker
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class DesktopFeedRefreshTest {
    @Test
    fun `refreshOnce announces new videos and forwards errors without throwing`() = runTest {
        val settings = InMemorySettingsStore()
        settings.putLong(PreferenceKeys.LAST_REFRESHED_FEED_TIME, 1_000L)
        val notices = mutableListOf<NewVideoNotice>()
        val scheduler =
            DesktopFeedRefreshScheduler(
                scope = backgroundScope,
                settings = settings,
                onNewVideos = { notices += it },
                checker =
                    FeedNotificationChecker(
                        settings = settings,
                        fetchFeed = {
                            listOf(
                                StreamItem(
                                    url = "/watch?v=new1",
                                    title = "New Video",
                                    uploaderName = "Channel A",
                                    uploaderUrl = "/channel/UC_A",
                                    uploaded = 2_000L,
                                ),
                            )
                        },
                        mutedChannelIds = { emptySet() },
                    ),
            )

        scheduler.refreshOnce()

        assertEquals(listOf(NewVideoNotice("Channel A", "New Video", 1)), notices)

        val errors = mutableListOf<String>()
        val failing =
            DesktopFeedRefreshScheduler(
                scope = backgroundScope,
                settings = settings,
                onNewVideos = {},
                onError = { errors += it },
                checker =
                    FeedNotificationChecker(
                        settings = settings,
                        fetchFeed = { error("boom") },
                        mutedChannelIds = { emptySet() },
                    ),
            )
        failing.refreshOnce()
        assertTrue(errors == listOf("boom"))
    }
}
