package com.github.libretube.shared.ui.settings

import com.github.libretube.domain.settings.AppSettings
import com.github.libretube.domain.settings.Dependency
import com.github.libretube.shared.ui.resources.Res
import com.github.libretube.shared.ui.resources.alternative_pip_controls
import com.github.libretube.shared.ui.resources.alternative_pip_controls_summary
import com.github.libretube.shared.ui.resources.autoRotatePlayer
import com.github.libretube.shared.ui.resources.autoRotatePlayer_summary
import com.github.libretube.shared.ui.resources.auto_fullscreen_shorts
import com.github.libretube.shared.ui.resources.autoplay_countdown
import com.github.libretube.shared.ui.resources.autoplay_countdown_summary
import com.github.libretube.shared.ui.resources.behavior
import com.github.libretube.shared.ui.resources.buffering_goal
import com.github.libretube.shared.ui.resources.buffering_goal_summary
import com.github.libretube.shared.ui.resources.caption_settings
import com.github.libretube.shared.ui.resources.captions
import com.github.libretube.shared.ui.resources.captions_size
import com.github.libretube.shared.ui.resources.default_subtitle_language
import com.github.libretube.shared.ui.resources.double_tap_seek
import com.github.libretube.shared.ui.resources.double_tap_seek_summary
import com.github.libretube.shared.ui.resources.fullscreen_gestures
import com.github.libretube.shared.ui.resources.fullscreen_orientation
import com.github.libretube.shared.ui.resources.gestures
import com.github.libretube.shared.ui.resources.long_press_fast_forward
import com.github.libretube.shared.ui.resources.long_press_fast_forward_summary
import com.github.libretube.shared.ui.resources.misc
import com.github.libretube.shared.ui.resources.pauseOnScreenOff
import com.github.libretube.shared.ui.resources.pauseOnScreenOff_summary
import com.github.libretube.shared.ui.resources.pinch_control
import com.github.libretube.shared.ui.resources.pinch_control_summary
import com.github.libretube.shared.ui.resources.play_automatically
import com.github.libretube.shared.ui.resources.play_automatically_summary
import com.github.libretube.shared.ui.resources.player
import com.github.libretube.shared.ui.resources.rich_caption_rendering
import com.github.libretube.shared.ui.resources.rich_caption_rendering_summary
import com.github.libretube.shared.ui.resources.seek_increment
import com.github.libretube.shared.ui.resources.swipe_controls
import com.github.libretube.shared.ui.resources.swipe_controls_summary
import com.github.libretube.shared.ui.resources.system_caption_style

private val SeekIncrement = AppSettings.SeekStep
private val CaptionsSize = AppSettings.CaptionsSize
private val BufferingGoal = AppSettings.BufferingGoal

internal fun playerPage() =
    SettingsPage(
        title = Res.string.player,
        sections =
            listOf(
                SettingsSection(Res.string.gestures, playerRows1()),
                SettingsSection(Res.string.behavior, playerRows2()),
                SettingsSection(Res.string.captions, playerRows3()),
                SettingsSection(Res.string.misc, playerRows4()),
            ),
    )

private fun playerRows1() =
    listOf(
        SwitchRow(
            Res.string.swipe_controls,
            AppSettings.SwipeControls,
            summary = Res.string.swipe_controls_summary,
        ),
        SwitchRow(Res.string.fullscreen_gestures, AppSettings.FullscreenGestures),
        SwitchRow(
            Res.string.pinch_control,
            AppSettings.PinchControl,
            summary = Res.string.pinch_control_summary,
        ),
        SwitchRow(
            Res.string.double_tap_seek,
            AppSettings.DoubleTapSeek,
            summary = Res.string.double_tap_seek_summary,
        ),
        SwitchRow(
            Res.string.long_press_fast_forward,
            AppSettings.LongPressFastForward,
            summary = Res.string.long_press_fast_forward_summary,
        ),
    )

private fun playerRows2() =
    listOf(
        SliderRow(Res.string.seek_increment, SeekIncrement),
        SwitchRow(
            Res.string.autoRotatePlayer,
            AppSettings.AutoFullscreen,
            summary = Res.string.autoRotatePlayer_summary,
        ),
        ChoiceRow(
            Res.string.fullscreen_orientation,
            AppSettings.FullscreenOrientation,
            FullscreenOrientationOptions,
            dependsOn = Dependency(AppSettings.AutoFullscreen, whenOn = false),
        ),
        SwitchRow(
            Res.string.autoplay_countdown,
            AppSettings.AutoplayCountdown,
            summary = Res.string.autoplay_countdown_summary,
        ),
    )

private fun playerRows3() =
    listOf(
        SwitchRow(Res.string.system_caption_style, AppSettings.SystemCaptionStyle),
        ActionRow(
            Res.string.caption_settings,
            "caption_settings",
            dependsOn = Dependency(AppSettings.SystemCaptionStyle),
        ),
        SwitchRow(
            Res.string.rich_caption_rendering,
            AppSettings.RichCaptions,
            summary = Res.string.rich_caption_rendering_summary,
        ),
        SliderRow(Res.string.captions_size, CaptionsSize),
        ChoiceRow(
            Res.string.default_subtitle_language,
            AppSettings.CaptionLanguage,
            Options.Platform,
        ),
    )

private fun playerRows4() =
    listOf(
        NumberRow(
            Res.string.buffering_goal,
            BufferingGoal,
            summary = Res.string.buffering_goal_summary,
        ),
        SwitchRow(
            Res.string.alternative_pip_controls,
            AppSettings.AlternativePipControls,
            summary = Res.string.alternative_pip_controls_summary,
        ),
        SwitchRow(
            Res.string.auto_fullscreen_shorts,
            AppSettings.AutoFullscreenShorts,
        ),
        SwitchRow(
            Res.string.pauseOnScreenOff,
            AppSettings.PauseOnScreenOff,
            summary = Res.string.pauseOnScreenOff_summary,
        ),
        SwitchRow(
            Res.string.play_automatically,
            AppSettings.PlayAutomatically,
            summary = Res.string.play_automatically_summary,
        ),
    )
