package com.github.libretube.domain.feed

import com.github.libretube.api.obj.StreamItem
import com.github.libretube.constants.PreferenceKeys
import com.github.libretube.data.settings.InMemorySettingsStore
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class FeedNotificationCheckerTest {
    @Test
    fun `returns Disabled when notifications switch is off`() = runTest {
        val settings = InMemorySettingsStore()
        settings.putBoolean(PreferenceKeys.NOTIFICATION_ENABLED, false)
        val checker =
            FeedNotificationChecker(
                settings = settings,
                fetchFeed = { error("must not fetch when disabled") },
                mutedChannelIds = { emptySet() },
            )

        assertEquals(FeedNotificationResult.Disabled, checker.check())
    }

    @Test
    fun `quiet hours handle normal window and midnight wraparound`() = runTest {
        val settings = InMemorySettingsStore()
        settings.putBoolean(PreferenceKeys.NOTIFICATION_TIME_ENABLED, true)
        settings.putString(PreferenceKeys.NOTIFICATION_START_TIME, "22:00")
        settings.putString(PreferenceKeys.NOTIFICATION_END_TIME, "07:00")

        // 23:00 is outside the quiet range [07:00..22:00] -> allowed
        assertTrue(FeedNotificationChecker.isWithinNotificationHours(settings, 23 * 60))
        // 06:00 is outside [07:00..22:00] -> allowed
        assertTrue(FeedNotificationChecker.isWithinNotificationHours(settings, 6 * 60))
        // 12:00 is inside [07:00..22:00] -> blocked
        assertFalse(FeedNotificationChecker.isWithinNotificationHours(settings, 12 * 60))

        val checker =
            FeedNotificationChecker(
                settings = settings,
                fetchFeed = { error("must not fetch outside hours") },
                mutedChannelIds = { emptySet() },
                nowMinutes = { 12 * 60 },
            )
        assertEquals(FeedNotificationResult.OutsideNotificationHours, checker.check())
    }

    @Test
    fun `first run seeds baseline without notifying and preserves user-seen timestamp`() = runTest {
        val settings = InMemorySettingsStore()
        val checker =
            FeedNotificationChecker(
                settings = settings,
                fetchFeed = {
                    listOf(
                        stream("upcoming", "UC_A", 9_000L, isUpcoming = true),
                        stream("newest", "UC_A", 5_000L),
                        stream("older", "UC_A", 3_000L),
                    )
                },
                mutedChannelIds = { emptySet() },
            )

        assertEquals(FeedNotificationResult.FirstRunSeeded, checker.check())
        assertEquals(5_000L, settings.getLong(PreferenceKeys.LAST_REFRESHED_FEED_TIME, 0L))
        assertEquals(0L, settings.getLong(PreferenceKeys.LAST_USER_SEEN_FEED_TIME, 0L))
    }

    @Test
    fun `filters upcoming shorts muted blank channels and advances timestamp`() = runTest {
        val settings = InMemorySettingsStore()
        settings.putLong(PreferenceKeys.LAST_REFRESHED_FEED_TIME, 1_000L)
        settings.putBoolean(PreferenceKeys.SHORTS_NOTIFICATIONS, false)
        val valid = stream("new", "UC_A", 2_000L)
        val checker =
            FeedNotificationChecker(
                settings = settings,
                fetchFeed = {
                    listOf(
                        stream("upcoming", "UC_A", 9_000L, isUpcoming = true),
                        stream("short", "UC_B", 3_500L, isShort = true),
                        stream("muted", "UC_MUTED", 3_000L),
                        stream("blank", null, 2_500L),
                        valid,
                        stream("old", "UC_A", 500L),
                    )
                },
                mutedChannelIds = { setOf("UC_MUTED") },
            )

        val result = checker.check()

        assertEquals(FeedNotificationResult.NewVideos(mapOf("UC_A" to listOf(valid))), result)
        assertEquals(3_500L, settings.getLong(PreferenceKeys.LAST_REFRESHED_FEED_TIME, 0L))
    }

    @Test
    fun `fetch failure returns Failed without advancing timestamp`() = runTest {
        val settings = InMemorySettingsStore()
        settings.putLong(PreferenceKeys.LAST_REFRESHED_FEED_TIME, 1_000L)
        val boom = IllegalStateException("offline")
        val checker =
            FeedNotificationChecker(
                settings = settings,
                fetchFeed = { throw boom },
                mutedChannelIds = { emptySet() },
            )

        val result = checker.check()

        assertTrue(result is FeedNotificationResult.Failed)
        assertEquals(boom, (result as FeedNotificationResult.Failed).cause)
        assertEquals(1_000L, settings.getLong(PreferenceKeys.LAST_REFRESHED_FEED_TIME, 0L))
    }

    private fun stream(
        id: String,
        channel: String?,
        uploaded: Long,
        isShort: Boolean = false,
        isUpcoming: Boolean = false,
    ) =
        StreamItem(
            url = if (isShort) "/shorts/$id" else "/watch?v=$id",
            title = id,
            uploaderUrl = channel?.let { "/channel/$it" },
            uploaded = if (isUpcoming) Long.MAX_VALUE / 2 else uploaded,
            isShort = isShort,
        )
}
