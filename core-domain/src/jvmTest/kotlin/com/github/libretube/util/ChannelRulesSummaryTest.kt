package com.github.libretube.util

import com.github.libretube.db.obj.LocalSubscription
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ChannelRulesSummaryTest {
    private fun sub(id: String, name: String? = null) =
        LocalSubscription(channelId = id, name = name, avatar = "avatar-$id")

    private fun summary(
        subscriptions: List<LocalSubscription> = emptyList(),
        optOut: Set<String> = emptySet(),
        audioOnly: Set<String> = emptySet(),
        seriesOnly: Set<String> = emptySet(),
        muted: Set<String> = emptySet(),
    ) = buildChannelRulesSummary(subscriptions, optOut, audioOnly, seriesOnly, muted)

    @Test
    fun `blank preferences and subscriptions without rules produce no entries`() {
        val blank = "".split(",").toSet() + "  "

        assertEquals(
            ChannelRulesSummary(emptyList(), emptyList(), 0),
            summary(listOf(sub("UC_A")), blank, blank, blank, blank),
        )
    }

    @Test
    fun `subscribed channel carries its rules and display details`() {
        val result =
            summary(listOf(sub("UC_A", "A")), optOut = setOf("UC_A"), seriesOnly = setOf("UC_A"))

        assertEquals(
            listOf(ChannelRuleEntry("UC_A", "A", "avatar-UC_A", true, true, false, true, false)),
            result.subscribedWithRules,
        )
        assertTrue(result.orphanedWithRules.isEmpty())
        assertEquals(1, result.optOutCount)
    }

    @Test
    fun `leftover rules of unsubscribed channels are orphaned and opt-outs still count`() {
        val result =
            summary(
                listOf(sub("UC_A")),
                optOut = setOf("UC_GONE"),
                audioOnly = setOf("UC_A"),
                muted = setOf("UC_GONE"),
            )

        val orphan = result.orphanedWithRules.single()
        assertFalse(orphan.isSubscribed)
        assertTrue(orphan.musicRemovalOptOut && orphan.notificationsMuted)
        assertTrue(result.subscribedWithRules.single().audioOnlyDefault)
        assertEquals(1, result.optOutCount)
    }

    @Test
    fun `URL and bare IDs merge and match Access Control normalization`() {
        val handleUrl = "https://www.youtube.com/@handle"
        val result =
            summary(
                listOf(sub("UC_A")),
                optOut = setOf("https://www.youtube.com/channel/UC_A", " UC_A", handleUrl),
                muted = setOf("/channel/UC_A", handleUrl),
            )

        assertEquals("UC_A", result.subscribedWithRules.single().channelId)
        val handle = result.orphanedWithRules.single()
        assertEquals(normalizeChannelId(handleUrl), handle.channelId)
        assertTrue(handle.musicRemovalOptOut && handle.notificationsMuted)
        assertEquals(2, result.optOutCount)
    }

    @Test
    fun `opt-outs sort first, then by name falling back to ID`() {
        val result =
            summary(
                listOf(sub("UC_1", "zeta"), sub("UC_2", "Beta"), sub("UC_3", "alpha"), sub("M")),
                optOut = setOf("UC_1"),
                audioOnly = setOf("UC_2", "UC_3", "M"),
            )

        assertEquals(
            listOf("UC_1", "UC_3", "UC_2", "M"),
            result.subscribedWithRules.map { it.channelId },
        )
    }
}
