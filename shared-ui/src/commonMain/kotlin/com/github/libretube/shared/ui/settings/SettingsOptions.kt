package com.github.libretube.shared.ui.settings

import com.github.libretube.shared.ui.resources.Res
import com.github.libretube.shared.ui.resources.always
import com.github.libretube.shared.ui.resources.aspect_ratio
import com.github.libretube.shared.ui.resources.audio
import com.github.libretube.shared.ui.resources.auto
import com.github.libretube.shared.ui.resources.auto_quality
import com.github.libretube.shared.ui.resources.auto_rotation
import com.github.libretube.shared.ui.resources.automatic
import com.github.libretube.shared.ui.resources.automatic_once
import com.github.libretube.shared.ui.resources.best_available
import com.github.libretube.shared.ui.resources.best_quality
import com.github.libretube.shared.ui.resources.checking_frequency_12_hours
import com.github.libretube.shared.ui.resources.checking_frequency_15_minutes
import com.github.libretube.shared.ui.resources.checking_frequency_1_day
import com.github.libretube.shared.ui.resources.checking_frequency_2_hours
import com.github.libretube.shared.ui.resources.checking_frequency_30_minutes
import com.github.libretube.shared.ui.resources.checking_frequency_60_minutes
import com.github.libretube.shared.ui.resources.checking_frequency_6_hours
import com.github.libretube.shared.ui.resources.color_blue
import com.github.libretube.shared.ui.resources.color_green
import com.github.libretube.shared.ui.resources.color_purple
import com.github.libretube.shared.ui.resources.color_red
import com.github.libretube.shared.ui.resources.color_violet
import com.github.libretube.shared.ui.resources.color_yellow
import com.github.libretube.shared.ui.resources.darkTheme
import com.github.libretube.shared.ui.resources.disabled
import com.github.libretube.shared.ui.resources.enabled
import com.github.libretube.shared.ui.resources.landscape
import com.github.libretube.shared.ui.resources.lightTheme
import com.github.libretube.shared.ui.resources.lowest_available
import com.github.libretube.shared.ui.resources.manual
import com.github.libretube.shared.ui.resources.material_you
import com.github.libretube.shared.ui.resources.network_all
import com.github.libretube.shared.ui.resources.network_metered
import com.github.libretube.shared.ui.resources.network_wifi
import com.github.libretube.shared.ui.resources.never
import com.github.libretube.shared.ui.resources.no_audio
import com.github.libretube.shared.ui.resources.no_video
import com.github.libretube.shared.ui.resources.off
import com.github.libretube.shared.ui.resources.portrait
import com.github.libretube.shared.ui.resources.same_as_fullscreen
import com.github.libretube.shared.ui.resources.systemDefault
import com.github.libretube.shared.ui.resources.theme_monochrome
import com.github.libretube.shared.ui.resources.videos
import com.github.libretube.shared.ui.resources.worst_quality

internal val OrientationOptions =
    Options.Fixed(
        Option("portrait", label = Res.string.portrait),
        Option("landscape", label = Res.string.landscape),
        Option("auto", label = Res.string.auto_rotation),
    )

internal val DownloadVideoQualityOptions =
    Options.Fixed(
        Option("best", label = Res.string.best_available),
        Option("1080", text = "1080p"),
        Option("720", text = "720p"),
        Option("480", text = "480p"),
        Option("360", text = "360p"),
        Option("none", label = Res.string.no_video),
    )

internal val DownloadAudioQualityOptions =
    Options.Fixed(
        Option("best", label = Res.string.best_available),
        Option("lowest", label = Res.string.lowest_available),
        Option("none", label = Res.string.no_audio),
    )

internal val DataSaverModeOptions =
    Options.Fixed(
        Option("disabled", label = Res.string.disabled),
        Option("metered", label = Res.string.network_metered),
        Option("enabled", label = Res.string.enabled),
    )

internal val WatchPositionOptions =
    Options.Fixed(
        Option("always", label = Res.string.always),
        Option("videos", label = Res.string.videos),
        Option("audio", label = Res.string.audio),
        Option("never", label = Res.string.never),
    )

internal val ThemesOptions =
    Options.Fixed(
        Option("A", label = Res.string.systemDefault),
        Option("L", label = Res.string.lightTheme),
        Option("D", label = Res.string.darkTheme),
    )

internal val AccentsOptions =
    Options.Fixed(
        Option("my", label = Res.string.material_you),
        Option("red", label = Res.string.color_red),
        Option("blue", label = Res.string.color_blue),
        Option("yellow", label = Res.string.color_yellow),
        Option("green", label = Res.string.color_green),
        Option("purple", label = Res.string.color_purple),
        Option("monochrome", label = Res.string.theme_monochrome),
        Option("violet", label = Res.string.color_violet),
    )

internal val GridOptions =
    Options.Fixed(
        Option("1", text = "1"),
        Option("2", text = "2"),
        Option("3", text = "3"),
        Option("4", text = "4"),
        Option("5", text = "5"),
        Option("6", text = "6"),
    )

internal val SbSkipOptions =
    Options.Fixed(
        Option("off", label = Res.string.off),
        Option("manual", label = Res.string.manual),
        Option("automatic", label = Res.string.automatic),
        Option("automatic_once", label = Res.string.automatic_once),
    )

internal val FullscreenOrientationOptions =
    Options.Fixed(
        Option("ratio", label = Res.string.aspect_ratio),
        Option("auto", label = Res.string.auto_rotation),
        Option("landscape", label = Res.string.landscape),
        Option("portrait", label = Res.string.portrait),
    )

internal val DefresOptions =
    Options.Fixed(
        Option("", label = Res.string.auto_quality),
        Option("2160p", text = "2160p"),
        Option("1440p", text = "1440p"),
        Option("1080p", text = "1080p"),
        Option("720p", text = "720p"),
        Option("480p", text = "480p"),
        Option("360p", text = "360p"),
        Option("240p", text = "240p"),
        Option("144p", text = "144p"),
    )

internal val DefresNoPortraitOptions =
    Options.Fixed(
        Option("", label = Res.string.same_as_fullscreen),
        Option("2160p", text = "2160p"),
        Option("1440p", text = "1440p"),
        Option("1080p", text = "1080p"),
        Option("720p", text = "720p"),
        Option("480p", text = "480p"),
        Option("360p", text = "360p"),
        Option("240p", text = "240p"),
        Option("144p", text = "144p"),
    )

internal val AudioQualityOptions =
    Options.Fixed(
        Option("auto", label = Res.string.auto),
        Option("worst", label = Res.string.worst_quality),
        Option("best", label = Res.string.best_quality),
    )

internal val CheckingFrequencyOptions =
    Options.Fixed(
        Option("15", label = Res.string.checking_frequency_15_minutes),
        Option("30", label = Res.string.checking_frequency_30_minutes),
        Option("60", label = Res.string.checking_frequency_60_minutes),
        Option("120", label = Res.string.checking_frequency_2_hours),
        Option("360", label = Res.string.checking_frequency_6_hours),
        Option("720", label = Res.string.checking_frequency_12_hours),
        Option("1440", label = Res.string.checking_frequency_1_day),
    )

internal val RequiredNetworkOptions =
    Options.Fixed(
        Option("all", label = Res.string.network_all),
        Option("wifi", label = Res.string.network_wifi),
        Option("metered", label = Res.string.network_metered),
    )
