package com.github.libretube.data.settings

import com.github.libretube.constants.PreferenceKeys
import kotlin.math.roundToInt

object PreferenceMigrations {
    private class PreferenceMigration(
        val fromVersion: Int,
        val toVersion: Int,
        val onMigration: (SettingsStore) -> Unit,
    )

    private const val FIRST_REMOVED_NAV_BAR_INDEX = 1
    private const val REMOVED_NAV_BAR_ITEM_COUNT = 2
    private const val SPEED_ROUNDING_STEPS = 4f

    private val REMOVED_SPONSOR_BLOCK_KEYS =
        listOf(
            "sb_enabled_key",
            "sb_notifications_key",
            "sb_contribute_key",
            "sb_user_id",
            "sb_highlights",
            "sb_enable_custom_colors",
            "dearrow",
            "dearrow_contribute_key",
        )

    private val SPONSOR_BLOCK_SEGMENTS =
        listOf(
            "sponsor",
            "intro",
            "selfpromo",
            "interaction",
            "outro",
            "filler",
            "music_offtopic",
            "preview",
            "exclusive_access",
            "hook",
        )

    private val REMOVED_V2_V3_KEYS =
        listOf(
            "player_audio_format",
            "lbry_hls",
            "confirm_unsubscribing",
            "legacy_subscriptions",
            "legacy_subscriptions_columns",
            "filter_history_type",
            "use_hls",
            "last_stream_video_id",
            "last_watched_feed_time",
            "last_feed_refresh_timestamp_millis",
            "custom_playback_speed",
            "background_playback_speed",
            "player_resize_mode",
            "alternative_videos_layout",
            "clearCustomInstances",
            "auth",
            "image_proxy_url",
            "dearrow",
            "unlimited_search_history",
            "sb_highlights",
            "audio_only_mode",
            "sb_contribute_key",
            "dearrow_contribute_key",
            "sb_user_id",
            "fallback_piped_proxy",
            "picture_in_picture",
            "pause_on_quit",
            "save_feed",
            "filer_feed",
            "max_concurrent_downloads",
            "grid",
            "sleep_timer_toggle",
            "sleep_timer_delay",
            "alternative_player_layout",
            "auto_rotation",
            "sb_show_markers",
            "autoplay",
            "sb_skip_manually_key",
            "player_screen_brightness",
            "selected_filer_feed",
            "selected_feed_filer",
            "feed_sort_oder",
            "player_video_format",
            "watch_position_toggle",
            "break_reminder_toggle",
            "break_reminder",
            "notification_open_queue",
            "data_saver_mode",
            "import_from_yt",
            "export_subs",
            "show_open_with",
            "player_swipe_control",
            "progressive_loading_interval",
            "limit_hls",
            "nav_bar_items",
            "trending_layout",
            "default_tab",
            "backup_settings",
            "restore_settings",
            "hide_trending_page",
            "sb_skip_manually",
            "download_location",
            "download_folder",
        )

    private val MIGRATIONS =
        arrayOf(
            PreferenceMigration(0, 1) {
                // Used to rewrite the SponsorBlock categories, which 15 -> 16 removes
            },
            PreferenceMigration(1, 2) {
                // Used to seed the trending category; Trending was removed in 14 -> 15
            },
            PreferenceMigration(2, 3) { store ->
                REMOVED_V2_V3_KEYS.forEach(store::remove)
            },
            PreferenceMigration(3, 4) { store ->
                listOf("video_codecs", "audio_codecs").forEach(store::remove)
            },
            PreferenceMigration(4, 5) { store ->
                store.remove("remember_playback_speed")
            },
            PreferenceMigration(5, 6) { store ->
                val raw =
                    store.getStringOrNull(PreferenceKeys.PLAYBACK_SPEED)
                        ?: return@PreferenceMigration
                val currentSpeed = raw.replace("F", "").toFloat()
                val speed =
                    (currentSpeed * SPEED_ROUNDING_STEPS).roundToInt() / SPEED_ROUNDING_STEPS
                store.putString(PreferenceKeys.PLAYBACK_SPEED, speed.toString())
            },
            PreferenceMigration(6, 7) { store ->
                store.remove("disable_video_image_proxy")
            },
            PreferenceMigration(7, 8) { store ->
                listOf(
                        "local_stream_extraction",
                        "full_local_mode",
                        "auth_instance_toggle",
                        "local_feed_extraction",
                    )
                    .forEach(store::remove)
            },
            PreferenceMigration(8, 9) { store ->
                listOf(
                        "label_visibility",
                        "playback_during_call",
                        "behavior_when_minimized",
                        "show_stream_thumbnails",
                        "watch_history_size",
                    )
                    .forEach(store::remove)
            },
            PreferenceMigration(9, 10) { store ->
                store.remove("autoplay_playlists")
                store.remove("queue_insert_related_videos")
            },
            PreferenceMigration(10, 11) { store ->
                store.remove("skip_buttons")
            },
            PreferenceMigration(11, 12) { store ->
                store.remove("youtube_data_source")
                store.remove("selectInstance")
            },
            PreferenceMigration(12, 13) { store ->
                store.remove("selected_share_host")
                store.remove("unlimited_search_history")
            },
            // A duplicate 7 -> 8 entry once stood here, so installs already sit at version 14
            PreferenceMigration(13, 14) { store ->
                store.remove("image_cache_size")
                store.remove("max_parallel_downloads")
            },
            PreferenceMigration(14, 15) { store ->
                store.remove("trending_category")
                store.remove("region")
                remapNavBarIndices(store)
            },
            // SponsorBlock behavior became fixed; DeArrow and contributing were removed
            PreferenceMigration(15, 16) { store ->
                REMOVED_SPONSOR_BLOCK_KEYS.forEach(store::remove)
                SPONSOR_BLOCK_SEGMENTS.forEach { segment ->
                    store.remove("${segment}_category")
                    store.remove("${segment}_color")
                }
            },
        )

    fun migrate(store: SettingsStore) {
        var currentPrefVersion = store.getInt(PreferenceKeys.PREFERENCE_VERSION, 0)
        while (currentPrefVersion < MIGRATIONS.size) {
            val next = currentPrefVersion + 1
            val migration = MIGRATIONS.find {
                it.fromVersion == currentPrefVersion && it.toVersion == next
            }
            migration?.onMigration?.invoke(store)
            currentPrefVersion++
            store.putInt(PreferenceKeys.PREFERENCE_VERSION, currentPrefVersion)
        }
    }

    private fun remapNavBarIndices(store: SettingsStore) {
        val navBarItems = store.getString(PreferenceKeys.NAVBAR_ITEMS, "")
        if (navBarItems.isNotEmpty()) {
            store.putString(
                PreferenceKeys.NAVBAR_ITEMS,
                remapNavBarItemsWithoutHomeAndTrends(navBarItems),
            )
        }

        val startFragment = store.getInt(PreferenceKeys.START_FRAGMENT, Int.MAX_VALUE)
        if (startFragment != Int.MAX_VALUE) {
            remapNavBarIndexWithoutHomeAndTrends(startFragment)?.let {
                store.putInt(PreferenceKeys.START_FRAGMENT, it)
            } ?: store.remove(PreferenceKeys.START_FRAGMENT)
        }
    }

    /**
     * Maps a position in the old bottom menu (Search, Home, Trends, Subscriptions, Library,
     * Downloads) to the current one (Search, Subscriptions, Library, Downloads), or null for Home
     * and Trends.
     */
    fun remapNavBarIndexWithoutHomeAndTrends(oldIndex: Int): Int? =
        when {
            oldIndex < 0 -> null
            oldIndex < FIRST_REMOVED_NAV_BAR_INDEX -> oldIndex
            oldIndex < FIRST_REMOVED_NAV_BAR_INDEX + REMOVED_NAV_BAR_ITEM_COUNT -> null
            else -> oldIndex - REMOVED_NAV_BAR_ITEM_COUNT
        }

    /**
     * Remaps a stored bottom bar order ("0,-1,3", where "-" marks a hidden tab) with
     * [remapNavBarIndexWithoutHomeAndTrends], dropping Home, Trends, and unreadable entries.
     */
    fun remapNavBarItemsWithoutHomeAndTrends(navBarItems: String): String =
        navBarItems
            .split(",")
            .mapNotNull { entry ->
                val hidden = entry.startsWith("-")
                entry
                    .removePrefix("-")
                    .toIntOrNull()
                    ?.let(::remapNavBarIndexWithoutHomeAndTrends)
                    ?.let { if (hidden) "-$it" else "$it" }
            }
            .joinToString(",")
}
