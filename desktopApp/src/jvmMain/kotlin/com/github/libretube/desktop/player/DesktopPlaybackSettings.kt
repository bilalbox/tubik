package com.github.libretube.desktop.player

import com.github.libretube.constants.PreferenceKeys
import com.github.libretube.data.settings.SettingsStore
import com.github.libretube.domain.settings.AppSettings
import com.github.libretube.util.ChannelSettingSet
import com.github.libretube.util.shouldStartAudioOnly

/** How the user wants videos to start. Read at each use, so a change applies to the next video. */
internal class DesktopPlaybackSettings(private val settings: SettingsStore) {
    private val audioOnlyChannels =
        ChannelSettingSet(
            read = { settings.getString(PreferenceKeys.AUDIO_ONLY_CHANNELS, "") },
            write = { settings.putString(PreferenceKeys.AUDIO_ONLY_CHANNELS, it) },
        )

    val maxHeight: Int
        get() =
            AppSettings.height(AppSettings.Resolution, settings)
                ?: DesktopStreamSelector.DEFAULT_MAX_HEIGHT

    val wantsLowestAudio: Boolean
        get() = AppSettings.AudioQuality.read(settings) == "worst"

    val seekMillis: Long
        get() = AppSettings.seekStepMillis(settings)

    val captionLanguage: String?
        get() = AppSettings.captionLanguage(settings)

    fun startsAudioOnly(isRequested: Boolean, ownerChannelId: String?): Boolean =
        shouldStartAudioOnly(
            audioOnlyRequested = isRequested,
            forceVideo = false,
            globalAudioOnly = AppSettings.AudioOnlyMode.read(settings),
            ownerAudioOnlyDefault = audioOnlyChannels.isEnabled(ownerChannelId),
        )

    /** Audio always starts by itself: there is no picture to press play on. */
    fun startsPlaying(isAudioOnly: Boolean): Boolean =
        isAudioOnly || AppSettings.PlayAutomatically.read(settings)
}
