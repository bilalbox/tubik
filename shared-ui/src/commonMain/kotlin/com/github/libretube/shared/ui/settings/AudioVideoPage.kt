package com.github.libretube.shared.ui.settings

import com.github.libretube.shared.ui.resources.Res
import com.github.libretube.shared.ui.resources.audio_video
import com.github.libretube.shared.ui.resources.defres
import com.github.libretube.shared.ui.resources.mobile_data
import com.github.libretube.shared.ui.resources.no_fullscreen_resolution
import com.github.libretube.shared.ui.resources.playerAudioQuality
import com.github.libretube.shared.ui.resources.wifi

internal fun audioVideoPage() =
    SettingsPage(
        title = Res.string.audio_video,
        sections =
            listOf(
                SettingsSection(Res.string.wifi, audioVideoRows1()),
                SettingsSection(Res.string.mobile_data, audioVideoRows2()),
            ),
    )

private fun audioVideoRows1() =
    listOf(
        ChoiceRow(Res.string.defres, StringSetting("default_res", ""), DefresOptions),
        ChoiceRow(
            Res.string.no_fullscreen_resolution,
            StringSetting("default_res_no_fullscreen", ""),
            DefresNoPortraitOptions,
        ),
        ChoiceRow(
            Res.string.playerAudioQuality,
            StringSetting("player_audio_quality", "auto"),
            AudioQualityOptions,
        ),
    )

private fun audioVideoRows2() =
    listOf(
        ChoiceRow(Res.string.defres, StringSetting("default_res_mobile", ""), DefresOptions),
        ChoiceRow(
            Res.string.no_fullscreen_resolution,
            StringSetting("default_res_mobile_no_fullscreen", ""),
            DefresNoPortraitOptions,
        ),
        ChoiceRow(
            Res.string.playerAudioQuality,
            StringSetting("player_audio_quality_mobile", "auto"),
            AudioQualityOptions,
        ),
    )
