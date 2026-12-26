package com.github.libretube.desktop

import com.github.libretube.api.SubscriptionHelper
import com.github.libretube.api.obj.StreamItem
import com.github.libretube.constants.PreferenceKeys
import com.github.libretube.data.settings.SettingsStore
import com.github.libretube.domain.feed.FeedNotificationChecker
import com.github.libretube.domain.feed.FeedNotificationResult
import com.github.libretube.repo.FeedRefresh
import com.github.libretube.util.ChannelSettingSet
import kotlin.time.Duration.Companion.minutes
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Periodically runs [FeedNotificationChecker] while desktop runs and forwards newly uploaded videos
 * to tray / in-app notices without mutating the live Subscriptions UI feed.
 */
@Suppress("LongParameterList") // Scope/settings/io/callbacks are independent ports.
class DesktopFeedRefreshScheduler(
    private val scope: CoroutineScope,
    private val settings: SettingsStore,
    private val io: CoroutineDispatcher = Dispatchers.IO,
    private val onNewVideos: (NewVideoNotice) -> Unit,
    private val onError: (String) -> Unit = {},
    private val checker: FeedNotificationChecker =
        FeedNotificationChecker(
            settings = settings,
            fetchFeed = { withContext(io) { SubscriptionHelper.getFeed(FeedRefresh.All) } },
            mutedChannelIds = { ChannelSettingSet.mutedNotifications.channelIds().toSet() },
        ),
) {
    private var job: Job? = null

    fun start() {
        if (job != null) return
        job =
            scope.launch(io) {
                while (isActive) {
                    delay(checkingInterval())
                    refreshOnce()
                }
            }
    }

    fun stop() {
        job?.cancel()
        job = null
    }

    /** Immediate check used by tests and startup (does not wait for the first delay). */
    suspend fun refreshOnce() {
        when (val result = checker.check()) {
            is FeedNotificationResult.NewVideos -> newVideoNotice(result.groups)?.let(onNewVideos)
            is FeedNotificationResult.Failed ->
                onError(result.cause.message ?: "Feed refresh failed")
            FeedNotificationResult.Disabled,
            FeedNotificationResult.OutsideNotificationHours,
            FeedNotificationResult.FirstRunSeeded,
            FeedNotificationResult.NoNewVideos -> Unit
        }
    }

    private fun checkingInterval() =
        settings
            .getString(PreferenceKeys.CHECKING_FREQUENCY, DEFAULT_FREQUENCY)
            .toLongOrNull()
            ?.coerceAtLeast(1L)
            ?.minutes ?: DEFAULT_FREQUENCY.toLong().minutes

    companion object {
        const val DEFAULT_FREQUENCY = "60"
        private const val MAX_TITLES = 3

        private fun newVideoNotice(groups: Map<String, List<StreamItem>>): NewVideoNotice? {
            if (groups.isEmpty()) return null
            val count = groups.values.sumOf { it.size }
            val title = groups.values.first().first().uploaderName ?: "New videos"
            val detail =
                groups.values.flatten().take(MAX_TITLES).mapNotNull { it.title }.joinToString(" · ")
            return NewVideoNotice(
                title = title,
                body = detail.ifBlank { "$count new videos" },
                count = count,
            )
        }
    }
}

data class NewVideoNotice(val title: String, val body: String, val count: Int)
