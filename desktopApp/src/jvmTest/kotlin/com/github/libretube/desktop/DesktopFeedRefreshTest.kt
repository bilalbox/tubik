package com.github.libretube.desktop

import com.github.libretube.api.obj.StreamItem
import com.github.libretube.constants.PreferenceKeys
import com.github.libretube.data.settings.InMemorySettingsStore
import com.github.libretube.shared.ui.app.lastFeedTime
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class DesktopFeedRefreshTest {
    @Test
    fun `groupNewStreams skips muted channels shorts and old items`() {
        val grouped =
            groupNewStreams(
                videoFeed =
                    listOf(
                        item("new", "UC_A", 2_000L),
                        item("old", "UC_A", 500L),
                        item("short", "UC_B", 2_500L, isShort = true),
                        item("muted", "UC_MUTED", 3_000L),
                        item("blank", null, 4_000L),
                    ),
                lastFeedCheckMillis = 1_000L,
                enableShorts = false,
                channelsToIgnore = listOf("UC_MUTED"),
            )
        assertEquals(mapOf("UC_A" to listOf(item("new", "UC_A", 2_000L))), grouped)
    }

    @Test
    fun `seedFirstRun records baseline without treating history as new`() {
        val settings = InMemorySettingsStore()
        assertTrue(seedFirstRun(0L, listOf(item("a", "UC", 5_000L)), settings))
        assertEquals(5_000L, settings.lastFeedTime(seenByUser = false))
        assertFalse(seedFirstRun(5_000L, listOf(item("b", "UC", 6_000L)), settings))
    }

    @Test
    fun `notification hours disabled always allows`() {
        val settings = InMemorySettingsStore()
        settings.putBoolean(PreferenceKeys.NOTIFICATION_TIME_ENABLED, false)
        assertTrue(isWithinNotificationHours(settings))
    }

    private fun item(
        id: String,
        channel: String?,
        uploaded: Long,
        isShort: Boolean = false,
    ) =
        StreamItem(
            url = id,
            title = id,
            uploaded = uploaded,
            uploaderName = "Uploader",
            uploaderUrl = channel?.let { "/channel/$it" },
            isShort = isShort,
        )
}
