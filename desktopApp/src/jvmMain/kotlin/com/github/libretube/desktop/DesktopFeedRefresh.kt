package com.github.libretube.desktop

import com.github.libretube.api.SubscriptionHelper
import com.github.libretube.api.obj.StreamItem
import com.github.libretube.constants.PreferenceKeys
import com.github.libretube.data.settings.SettingsStore
import com.github.libretube.extensions.toID
import com.github.libretube.repo.FeedRefresh
import com.github.libretube.shared.ui.app.FeedSession
import com.github.libretube.shared.ui.app.lastFeedTime
import com.github.libretube.shared.ui.app.updateLastFeedTime
import com.github.libretube.util.ChannelSettingSet
import java.time.LocalTime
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
 * While the app runs, periodically refresh the local feed (Android NotificationWorker intent) and
 * report newly uploaded videos for tray / in-app notices.
 */
@Suppress("LongParameterList") // Scope/settings/feed/io/callbacks are independent ports.
class DesktopFeedRefreshScheduler(
    private val scope: CoroutineScope,
    private val settings: SettingsStore,
    private val feed: FeedSession,
    private val io: CoroutineDispatcher = Dispatchers.IO,
    private val onNewVideos: (NewVideoNotice) -> Unit,
    private val onError: (String) -> Unit = {},
) {
    private var job: Job? = null

    fun start() {
        if (job != null) return
        job =
            scope.launch(io) {
                while (isActive) {
                    delay(checkingInterval())
                    maybeRefresh()
                }
            }
    }

    fun stop() {
        job?.cancel()
        job = null
    }

    /** Immediate refresh used by tests and startup (does not wait for the first delay). */
    suspend fun refreshOnce() {
        val lastCheck = settings.lastFeedTime(seenByUser = false)
        val videoFeed =
            withContext(io) {
                SubscriptionHelper.getFeed(FeedRefresh.All).filter { !it.isUpcoming }
            }
        feed.videoFeed.value = videoFeed
        notifyFromFeed(lastCheck, videoFeed)
    }

    private suspend fun maybeRefresh() {
        if (!settings.getBoolean(PreferenceKeys.NOTIFICATION_ENABLED, true)) return
        if (!isWithinNotificationHours(settings)) return
        runCatching { refreshOnce() }.onFailure { onError(it.message ?: "Feed refresh failed") }
    }

    private fun checkingInterval() =
        settings
            .getString(PreferenceKeys.CHECKING_FREQUENCY, DEFAULT_FREQUENCY)
            .toLongOrNull()
            ?.coerceAtLeast(1L)
            ?.minutes ?: DEFAULT_FREQUENCY.toLong().minutes

    private fun notifyFromFeed(lastCheck: Long, videoFeed: List<StreamItem>) {
        if (seedFirstRun(lastCheck, videoFeed, settings)) return
        val newest = videoFeed.firstOrNull()?.uploaded
        val groups =
            if (videoFeed.none { it.uploaded > lastCheck }) {
                newest?.let { settings.updateLastFeedTime(it, false) }
                emptyMap()
            } else {
                groupNewStreams(
                        videoFeed = videoFeed,
                        lastFeedCheckMillis = lastCheck,
                        enableShorts =
                            settings.getBoolean(PreferenceKeys.SHORTS_NOTIFICATIONS, false),
                        channelsToIgnore = ChannelSettingSet.mutedNotifications.channelIds(),
                    )
                    .also { newest?.let { time -> settings.updateLastFeedTime(time, false) } }
            }
        newVideoNotice(groups)?.let(onNewVideos)
    }

    companion object {
        const val DEFAULT_FREQUENCY = "60"
        private const val MAX_TITLES = 3

        private fun newVideoNotice(
            groups: Map<String, List<StreamItem>>,
        ): NewVideoNotice? {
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

internal fun isWithinNotificationHours(settings: SettingsStore): Boolean {
    if (!settings.getBoolean(PreferenceKeys.NOTIFICATION_TIME_ENABLED, false)) return true
    val start = runCatching {
        LocalTime.parse(
            settings.getString(PreferenceKeys.NOTIFICATION_START_TIME, "12:00"),
        )
    }
        .getOrDefault(LocalTime.NOON)
    val end = runCatching {
        LocalTime.parse(settings.getString(PreferenceKeys.NOTIFICATION_END_TIME, "12:00"))
    }
        .getOrDefault(LocalTime.NOON)
    val now = LocalTime.now()
    return if (start > end) now !in end..start else now in start..end
}

internal fun seedFirstRun(
    lastFeedCheckMillis: Long,
    videoFeed: List<StreamItem>,
    settings: SettingsStore,
): Boolean {
    if (lastFeedCheckMillis != 0L) return false
    videoFeed.firstOrNull()?.uploaded?.let { settings.updateLastFeedTime(it, seenByUser = false) }
    return true
}

internal fun groupNewStreams(
    videoFeed: List<StreamItem>,
    lastFeedCheckMillis: Long,
    enableShorts: Boolean,
    channelsToIgnore: Collection<String>,
): Map<String, List<StreamItem>> {
    val ignored = channelsToIgnore.toSet()
    return videoFeed
        .asSequence()
        .filter { it.uploaded > lastFeedCheckMillis }
        .filter { enableShorts || !it.isShort }
        .mapNotNull { item ->
            val channelId = item.uploaderUrl?.toID()?.takeIf { it.isNotEmpty() }
            if (channelId == null || channelId in ignored) null else channelId to item
        }
        .groupBy({ it.first }, { it.second })
}
