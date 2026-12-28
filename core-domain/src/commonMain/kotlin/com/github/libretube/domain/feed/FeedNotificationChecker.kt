package com.github.libretube.domain.feed

import com.github.libretube.api.obj.StreamItem
import com.github.libretube.constants.PreferenceKeys
import com.github.libretube.data.settings.SettingsStore
import com.github.libretube.domain.settings.AppSettings
import com.github.libretube.domain.settings.StringSetting
import com.github.libretube.extensions.toID
import java.time.LocalTime

/** Outcome of one background feed notification check. */
sealed interface FeedNotificationResult {
    data object Disabled : FeedNotificationResult

    data object OutsideNotificationHours : FeedNotificationResult

    data object FirstRunSeeded : FeedNotificationResult

    data object NoNewVideos : FeedNotificationResult

    data class NewVideos(val groups: Map<String, List<StreamItem>>) : FeedNotificationResult

    data class Failed(val cause: Throwable) : FeedNotificationResult
}

/**
 * Deep module owning the shared new-video notification check across Android and Desktop: quiet
 * hours (including midnight wraparound), first-run baseline seeding, `!isUpcoming` filtering,
 * Shorts toggle, muted-channel filtering, grouping by channel ID, and advancing
 * [PreferenceKeys.LAST_REFRESHED_FEED_TIME].
 */
class FeedNotificationChecker(
    private val settings: SettingsStore,
    private val fetchFeed: suspend () -> List<StreamItem>,
    private val mutedChannelIds: () -> Set<String>,
    private val nowMinutes: () -> Int = {
        val now = LocalTime.now()
        now.hour * MINUTES_PER_HOUR + now.minute
    },
    private val checkEnabledFlag: Boolean = true,
) {
    suspend fun check(): FeedNotificationResult =
        when {
            checkEnabledFlag && !AppSettings.Notifications.read(settings) ->
                FeedNotificationResult.Disabled
            !isWithinNotificationHours(settings, nowMinutes()) ->
                FeedNotificationResult.OutsideNotificationHours
            else ->
                try {
                    evaluateFeed(fetchFeed().filter { !it.isUpcoming })
                } catch (
                    @Suppress(
                        "TooGenericExceptionCaught",
                    ) // Caller retries or reports any feed failure.
                    e: Exception,) {
                    FeedNotificationResult.Failed(e)
                }
        }

    private fun evaluateFeed(videoFeed: List<StreamItem>): FeedNotificationResult {
        val lastCheck = settings.getLong(PreferenceKeys.LAST_REFRESHED_FEED_TIME, 0L)
        val newest = videoFeed.firstOrNull()?.uploaded
        return when {
            lastCheck == 0L -> {
                newest?.let(::advanceLastRefreshedFeedTime)
                FeedNotificationResult.FirstRunSeeded
            }
            videoFeed.none { it.uploaded > lastCheck } -> {
                newest?.let(::advanceLastRefreshedFeedTime)
                FeedNotificationResult.NoNewVideos
            }
            else -> {
                val enableShorts = AppSettings.ShortsNotifications.read(settings)
                val ignored = mutedChannelIds()
                val groups =
                    videoFeed
                        .asSequence()
                        .filter { it.uploaded > lastCheck }
                        .filter { enableShorts || !it.isShort }
                        .mapNotNull { item ->
                            val channelId = item.uploaderUrl?.toID()?.takeIf { it.isNotEmpty() }
                            if (channelId == null || channelId in ignored) null
                            else channelId to item
                        }
                        .groupBy({ it.first }, { it.second })
                newest?.let(::advanceLastRefreshedFeedTime)
                if (groups.isEmpty()) FeedNotificationResult.NoNewVideos
                else FeedNotificationResult.NewVideos(groups)
            }
        }
    }

    private fun advanceLastRefreshedFeedTime(time: Long) {
        if (settings.getLong(PreferenceKeys.LAST_REFRESHED_FEED_TIME, 0L) < time) {
            settings.putLong(PreferenceKeys.LAST_REFRESHED_FEED_TIME, time)
        }
    }

    companion object {
        const val DEFAULT_NOTIFICATION_TIME = "12:00"
        private const val MINUTES_PER_HOUR = 60

        fun isWithinNotificationHours(settings: SettingsStore, nowMinutes: Int): Boolean {
            if (!AppSettings.NotificationTime.read(settings)) return true
            val start = parseMinutes(settings, AppSettings.NotificationStart)
            val end = parseMinutes(settings, AppSettings.NotificationEnd)
            return if (start > end) {
                nowMinutes !in end..start
            } else {
                nowMinutes in start..end
            }
        }

        private fun parseMinutes(settings: SettingsStore, time: StringSetting): Int {
            val parsed = runCatching {
                LocalTime.parse(time.read(settings))
            }
                .getOrDefault(LocalTime.NOON)
            return parsed.hour * MINUTES_PER_HOUR + parsed.minute
        }
    }
}
