package com.github.libretube.domain.settings

import com.github.libretube.constants.PreferenceKeys as Keys
import com.github.libretube.data.settings.SettingsStore

/**
 * Every setting the user can change on a Settings page: its key, stored type and default, and which
 * app honours it. Read settings through here, never by raw key. A page shows a setting only on an
 * app that lists it, and `AppSettingsSupportTest` fails when a list and the code disagree.
 */
object AppSettings {
    // General
    val Language = StringSetting(Keys.LANGUAGE, "sys")
    val AudioOnlyMode = BooleanSetting(Keys.AUDIO_ONLY_MODE, false)
    /** The default depends on the device, so readers supply it with [StringSetting.copy]. */
    val Orientation = StringSetting(Keys.ORIENTATION, "")
    val SearchSuggestions = BooleanSetting(Keys.SEARCH_SUGGESTIONS, true)
    val RelatedVideos = BooleanSetting(Keys.RELATED_STREAMS, true)
    val DownloadLocation = StringSetting(Keys.DESKTOP_DOWNLOAD_LOCATION, "")
    val DownloadVideoQuality = StringSetting(Keys.DEFAULT_VIDEO_DOWNLOAD_QUALITY, "1080")
    val DownloadAudioQuality = StringSetting(Keys.DEFAULT_AUDIO_DOWNLOAD_QUALITY, "best")
    val LocalDislikes = BooleanSetting(Keys.LOCAL_RYD, true)
    val DataSaver = StringSetting(Keys.DATA_SAVER_MODE, "disabled")
    val NewVideosBadge = BooleanSetting(Keys.NEW_VIDEOS_BADGE, false)

    // History
    val SearchHistory = BooleanSetting(Keys.SEARCH_HISTORY_TOGGLE, true)
    val WatchHistory = BooleanSetting(Keys.WATCH_HISTORY_TOGGLE, true)
    val WatchPositions = StringSetting(Keys.WATCH_POSITIONS, "always")

    // Appearance
    val Theme = StringSetting(Keys.THEME_MODE, "A")
    val PureTheme = BooleanSetting(Keys.PURE_THEME, false)
    val AccentColor = StringSetting(Keys.ACCENT_COLOR, "tubik")
    /** The default depends on the device, so readers supply it with [StringSetting.copy]. */
    val GridColumns = StringSetting(Keys.GRID_COLUMNS_PORTRAIT, "")
    val GridColumnsLandscape = StringSetting(Keys.GRID_COLUMNS_LANDSCAPE, "")

    // Player
    val SwipeControls = BooleanSetting(Keys.PLAYER_SWIPE_CONTROLS, true)
    val FullscreenGestures = BooleanSetting(Keys.FULLSCREEN_GESTURES, false)
    val PinchControl = BooleanSetting(Keys.PLAYER_PINCH_CONTROL, true)
    val DoubleTapSeek = BooleanSetting(Keys.DOUBLE_TAP_TO_SEEK, true)
    val LongPressFastForward = BooleanSetting(Keys.LONG_PRESS_FAST_FORWARD, false)
    val SeekStep = FloatTextSetting(Keys.SEEK_INCREMENT, 10.0f, 5.0f..60.0f, 5.0f)
    val AutoFullscreen = BooleanSetting(Keys.AUTO_FULLSCREEN, false)
    val FullscreenOrientation = StringSetting(Keys.FULLSCREEN_ORIENTATION, "ratio")
    val AutoplayCountdown = BooleanSetting(Keys.AUTOPLAY_COUNTDOWN, false)
    val SystemCaptionStyle = BooleanSetting(Keys.SYSTEM_CAPTION_STYLE, true)
    val RichCaptions = BooleanSetting(Keys.RICH_CAPTION_RENDERING, false)
    val CaptionsSize = FloatTextSetting(Keys.CAPTIONS_SIZE, 18.0f, 8.0f..30.0f, 1.0f)
    val CaptionLanguage = StringSetting(Keys.DEFAULT_SUBTITLE, "")
    val BufferingGoal = IntTextSetting(Keys.BUFFERING_GOAL, 50)
    val AlternativePipControls = BooleanSetting(Keys.ALTERNATIVE_PIP_CONTROLS, false)
    val AutoFullscreenShorts = BooleanSetting(Keys.AUTO_FULLSCREEN_SHORTS, false)
    val PauseOnScreenOff = BooleanSetting(Keys.PAUSE_ON_SCREEN_OFF, false)
    val PlayAutomatically = BooleanSetting(Keys.PLAY_AUTOMATICALLY, true)

    // Audio and video
    val Resolution = StringSetting(Keys.DEFAULT_RESOLUTION, "")
    val ResolutionInline = StringSetting(Keys.DEFAULT_RESOLUTION + INLINE, "")
    val AudioQuality = StringSetting(Keys.PLAYER_AUDIO_QUALITY, "auto")
    val ResolutionMobile = StringSetting(Keys.DEFAULT_RESOLUTION_MOBILE, "")
    val ResolutionMobileInline = StringSetting(Keys.DEFAULT_RESOLUTION_MOBILE + INLINE, "")
    val AudioQualityMobile = StringSetting(Keys.PLAYER_AUDIO_QUALITY_MOBILE, "auto")

    // Notifications
    val Notifications = BooleanSetting(Keys.NOTIFICATION_ENABLED, true)
    val ShortsNotifications = BooleanSetting(Keys.SHORTS_NOTIFICATIONS, false)
    val CheckingFrequency = StringSetting(Keys.CHECKING_FREQUENCY, "60")
    val RequiredNetwork = StringSetting(Keys.REQUIRED_NETWORK, "all")
    val NotificationTime = BooleanSetting(Keys.NOTIFICATION_TIME_ENABLED, false)
    val NotificationStart = StringSetting(Keys.NOTIFICATION_START_TIME, "12:00")
    val NotificationEnd = StringSetting(Keys.NOTIFICATION_END_TIME, "12:00")

    // Main page and backups
    val AutoUpdate = BooleanSetting(Keys.AUTO_UPDATE_CHECK_ENABLED, true)
    val UpdateNotifications = BooleanSetting(Keys.UPDATE_NOTIFICATIONS_ENABLED, true)
    val TimestampInFilename = BooleanSetting(Keys.INCLUDE_TIMESTAMP_IN_BACKUP_FILENAME, false)

    /** The settings both apps honour. */
    private val onBoth: Set<SettingValue<*>> =
        setOf(
            AudioOnlyMode,
            SearchSuggestions,
            RelatedVideos,
            DownloadVideoQuality,
            DownloadAudioQuality,
            SearchHistory,
            WatchHistory,
            WatchPositions,
            Theme,
            PureTheme,
            AccentColor,
            SeekStep,
            CaptionLanguage,
            PlayAutomatically,
            Resolution,
            AudioQuality,
            Notifications,
            ShortsNotifications,
            CheckingFrequency,
            NotificationTime,
            NotificationStart,
            NotificationEnd,
            AutoUpdate,
            UpdateNotifications,
            TimestampInFilename,
        )

    val OnDesktop: Set<SettingValue<*>> = onBoth + DownloadLocation

    val OnAndroid: Set<SettingValue<*>> =
        onBoth +
            setOf(
                Language,
                Orientation,
                LocalDislikes,
                DataSaver,
                NewVideosBadge,
                GridColumns,
                GridColumnsLandscape,
                SwipeControls,
                FullscreenGestures,
                PinchControl,
                DoubleTapSeek,
                LongPressFastForward,
                AutoFullscreen,
                FullscreenOrientation,
                AutoplayCountdown,
                SystemCaptionStyle,
                RichCaptions,
                CaptionsSize,
                BufferingGoal,
                AlternativePipControls,
                AutoFullscreenShorts,
                PauseOnScreenOff,
                ResolutionInline,
                ResolutionMobile,
                ResolutionMobileInline,
                AudioQualityMobile,
                RequiredNetwork,
            )

    fun seekStepMillis(store: SettingsStore): Long =
        SeekStep.read(store).toLong() * MILLIS_PER_SECOND

    /** The language to turn captions on in, without its region, or null to leave them off. */
    fun captionLanguage(store: SettingsStore): String? =
        CaptionLanguage.read(store).substringBefore('-').takeIf { it.isNotEmpty() }

    /** The height chosen in one of the resolution settings, or null for Auto. */
    fun height(resolution: StringSetting, store: SettingsStore): Int? =
        resolution.read(store).removeSuffix("p").toIntOrNull()

    /** Suffix of the resolution used while the player isn't fullscreen. */
    private const val INLINE = "_no_fullscreen"
    private const val MILLIS_PER_SECOND = 1_000L
}
