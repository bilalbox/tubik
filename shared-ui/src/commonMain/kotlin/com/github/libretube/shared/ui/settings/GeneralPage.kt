package com.github.libretube.shared.ui.settings

import com.github.libretube.constants.PreferenceKeys
import com.github.libretube.shared.ui.resources.Res
import com.github.libretube.shared.ui.resources.advanced
import com.github.libretube.shared.ui.resources.audio_only_mode
import com.github.libretube.shared.ui.resources.audio_only_mode_summary
import com.github.libretube.shared.ui.resources.changeLanguage
import com.github.libretube.shared.ui.resources.customization
import com.github.libretube.shared.ui.resources.data_saver_mode
import com.github.libretube.shared.ui.resources.data_saver_mode_summary
import com.github.libretube.shared.ui.resources.default_audio_quality
import com.github.libretube.shared.ui.resources.default_video_quality
import com.github.libretube.shared.ui.resources.download_location
import com.github.libretube.shared.ui.resources.download_location_summary
import com.github.libretube.shared.ui.resources.downloads
import com.github.libretube.shared.ui.resources.general
import com.github.libretube.shared.ui.resources.local_ryd
import com.github.libretube.shared.ui.resources.local_ryd_summary
import com.github.libretube.shared.ui.resources.location
import com.github.libretube.shared.ui.resources.misc
import com.github.libretube.shared.ui.resources.new_videos_badge
import com.github.libretube.shared.ui.resources.new_videos_badge_summary
import com.github.libretube.shared.ui.resources.related_streams
import com.github.libretube.shared.ui.resources.related_streams_summary
import com.github.libretube.shared.ui.resources.reset
import com.github.libretube.shared.ui.resources.screen_orientation
import com.github.libretube.shared.ui.resources.show_search_suggestions

internal fun generalPage(platform: PlatformDefaults) =
    SettingsPage(
        title = Res.string.general,
        sections =
            listOf(
                SettingsSection(Res.string.location, generalRows1()),
                SettingsSection(Res.string.customization, generalRows2(platform)),
                SettingsSection(Res.string.downloads, generalRows3(platform)),
                SettingsSection(Res.string.advanced, generalRows4()),
                SettingsSection(Res.string.misc, generalRows5()),
            ),
    )

private fun generalRows1() =
    listOf(
        ChoiceRow(Res.string.changeLanguage, StringSetting("language", "sys"), Options.Platform),
    )

private fun generalRows2(platform: PlatformDefaults) =
    listOf(
        SwitchRow(
            Res.string.audio_only_mode,
            BooleanSetting("audio_only_mode", false),
            summary = Res.string.audio_only_mode_summary,
        ),
        ChoiceRow(
            Res.string.screen_orientation,
            StringSetting("orientation", platform.orientation),
            OrientationOptions,
        ),
        SwitchRow(Res.string.show_search_suggestions, BooleanSetting("search_suggestions", true)),
        SwitchRow(
            Res.string.related_streams,
            BooleanSetting("related_streams_toggle", true),
            summary = Res.string.related_streams_summary,
        ),
    )

private fun generalRows3(platform: PlatformDefaults) = buildList {
    if (platform.supportsDownloadLocation) {
        add(
            TextRow(
                Res.string.download_location,
                StringSetting(PreferenceKeys.DESKTOP_DOWNLOAD_LOCATION, ""),
                summary = Res.string.download_location_summary,
            ),
        )
    }
    add(
        ChoiceRow(
            Res.string.default_video_quality,
            StringSetting("default_video_download_quality", "1080"),
            DownloadVideoQualityOptions,
        ),
    )
    add(
        ChoiceRow(
            Res.string.default_audio_quality,
            StringSetting("default_audio_download_quality", "best"),
            DownloadAudioQualityOptions,
        ),
    )
}

private fun generalRows4() =
    listOf(
        SwitchRow(
            Res.string.local_ryd,
            BooleanSetting("local_return_youtube_dislikes", true),
            summary = Res.string.local_ryd_summary,
        ),
        ChoiceRow(
            Res.string.data_saver_mode,
            StringSetting("data_saver_mode_key", "disabled"),
            DataSaverModeOptions,
            summary = Res.string.data_saver_mode_summary,
        ),
        SwitchRow(
            Res.string.new_videos_badge,
            BooleanSetting("new_videos_badge", false),
            summary = Res.string.new_videos_badge_summary,
        ),
    )

private fun generalRows5() =
    listOf(
        ActionRow(Res.string.reset, "reset_settings"),
    )
