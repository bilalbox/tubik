package com.github.libretube.shared.ui.app

import com.github.libretube.api.SubscriptionHelper
import com.github.libretube.api.obj.StreamItem
import com.github.libretube.api.obj.Subscription
import com.github.libretube.constants.PreferenceKeys
import com.github.libretube.data.settings.SettingsStore
import com.github.libretube.db.obj.SubscriptionGroup
import com.github.libretube.repo.FeedProgress
import com.github.libretube.repo.FeedRefresh
import kotlin.concurrent.Volatile
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch

/**
 * The feed and the subscriptions while the app runs, shared by the screens that show them. Every
 * fetch replaces the one before; only the newest reports what it got.
 */
class FeedSession(
    private val scope: CoroutineScope,
    private val io: CoroutineDispatcher,
    private val settings: () -> SettingsStore,
) {
    val videoFeed = MutableStateFlow<List<StreamItem>?>(null)
    val subscriptions = MutableStateFlow<List<Subscription>?>(null)
    val feedProgress = MutableStateFlow<FeedProgress?>(null)
    val feedError = MutableStateFlow(false)
    val groups = MutableStateFlow<List<SubscriptionGroup>?>(null)

    private val feedJobLock = Any()
    private var fetchFeedJob: Job? = null
    private var feedGeneration: Long = 0L

    @Volatile
    var lastLoadedSubscriptionsRevision: Long = -1L
        private set

    @Volatile
    var isFeedFetchInFlight: Boolean = false
        private set

    @Volatile private var inFlightSubscriptionsRevision: Long = -1L

    fun hasPendingSubscriptionChanges(): Boolean =
        lastLoadedSubscriptionsRevision != SubscriptionHelper.subscriptionsRevision.value

    fun needsSubscriptionRefresh(
        revision: Long = SubscriptionHelper.subscriptionsRevision.value,
    ): Boolean =
        lastLoadedSubscriptionsRevision != revision &&
            (!isFeedFetchInFlight || inFlightSubscriptionsRevision != revision)

    /** @param onError told if this fetch fails and no newer one was started */
    fun fetchFeed(refresh: FeedRefresh, onError: (Throwable) -> Unit) {
        synchronized(feedJobLock) { launchFeedFetchLocked(refresh, onError) }
    }

    private fun launchFeedFetchLocked(refresh: FeedRefresh, onError: (Throwable) -> Unit): Job {
        fetchFeedJob?.cancel()
        val generation = ++feedGeneration
        val targetRevision = SubscriptionHelper.subscriptionsRevision.value
        isFeedFetchInFlight = true
        inFlightSubscriptionsRevision = targetRevision
        feedError.value = false

        lateinit var job: Job
        job =
            scope.launch(io) {
                try {
                    val loadedFeed =
                        try {
                            SubscriptionHelper.getFeed(refresh) { progress ->
                                if (feedGeneration == generation) feedProgress.value = progress
                            }
                        } catch (e: CancellationException) {
                            throw e
                        } catch (@Suppress("TooGenericExceptionCaught") e: Exception) {
                            if (feedGeneration == generation) {
                                onError(e)
                                feedProgress.value = null
                                feedError.value = true
                            }
                            return@launch
                        }

                    synchronized(feedJobLock) {
                        if (feedGeneration != generation) return@launch
                        isFeedFetchInFlight = false
                        inFlightSubscriptionsRevision = -1L
                        if (fetchFeedJob === job) fetchFeedJob = null
                        lastLoadedSubscriptionsRevision = targetRevision
                    }
                    feedProgress.value = null
                    videoFeed.value = loadedFeed
                    loadedFeed
                        .firstOrNull { !it.isUpcoming }
                        ?.uploaded
                        ?.let { settings().updateLastFeedTime(it, seenByUser = false) }
                } finally {
                    synchronized(feedJobLock) {
                        if (feedGeneration == generation) {
                            isFeedFetchInFlight = false
                            inFlightSubscriptionsRevision = -1L
                            if (fetchFeedJob === job) fetchFeedJob = null
                        }
                    }
                }
            }
        fetchFeedJob = job
        return job
    }

    fun fetchSubscriptions(onError: (Throwable) -> Unit) {
        scope.launch(io) {
            val loaded =
                try {
                    SubscriptionHelper.getSubscriptions()
                } catch (e: CancellationException) {
                    throw e
                } catch (@Suppress("TooGenericExceptionCaught") e: Exception) {
                    onError(e)
                    return@launch
                }
            subscriptions.value = loaded
        }
    }
}

/** Remembers the newest video of the feed, and separately the newest one the user has seen. */
fun SettingsStore.updateLastFeedTime(time: Long, seenByUser: Boolean) {
    if (lastFeedTime(seenByUser = false) < time) {
        putLong(PreferenceKeys.LAST_REFRESHED_FEED_TIME, time)
    }
    if (seenByUser && lastFeedTime(seenByUser = true) < time) {
        putLong(PreferenceKeys.LAST_USER_SEEN_FEED_TIME, time)
    }
}

fun SettingsStore.lastFeedTime(seenByUser: Boolean): Long =
    getLong(
        if (seenByUser) PreferenceKeys.LAST_USER_SEEN_FEED_TIME
        else PreferenceKeys.LAST_REFRESHED_FEED_TIME,
        0,
    )
