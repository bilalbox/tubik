package com.github.libretube.repo

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SubscriptionFeedSelectionTest {
    @Test
    fun `an empty subscriptions list still needs a fetch after the user subscribes`() {
        assertTrue(shouldFetchFeedOnOpen(emptyList<Any>()))
    }

    @Test
    fun `a feed that already has videos is not fetched again just because the screen opened`() {
        assertFalse(shouldFetchFeedOnOpen(listOf("video")))
    }

    @Test
    fun `a non-empty feed refreshes when subscriptions changed since last load`() {
        assertTrue(shouldFetchFeedOnOpen(listOf("video"), subscriptionsChanged = true))
    }
}
