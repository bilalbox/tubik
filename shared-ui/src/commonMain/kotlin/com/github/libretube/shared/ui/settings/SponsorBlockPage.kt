package com.github.libretube.shared.ui.settings

import com.github.libretube.shared.ui.resources.Res
import com.github.libretube.shared.ui.resources.category_filler
import com.github.libretube.shared.ui.resources.category_filler_summary
import com.github.libretube.shared.ui.resources.category_highlight
import com.github.libretube.shared.ui.resources.category_highlight_summary
import com.github.libretube.shared.ui.resources.category_hook
import com.github.libretube.shared.ui.resources.category_hook_summary
import com.github.libretube.shared.ui.resources.category_interaction
import com.github.libretube.shared.ui.resources.category_interaction_summary
import com.github.libretube.shared.ui.resources.category_intro
import com.github.libretube.shared.ui.resources.category_intro_summary
import com.github.libretube.shared.ui.resources.category_music_offtopic
import com.github.libretube.shared.ui.resources.category_music_offtopic_summary
import com.github.libretube.shared.ui.resources.category_outro
import com.github.libretube.shared.ui.resources.category_outro_summary
import com.github.libretube.shared.ui.resources.category_preview
import com.github.libretube.shared.ui.resources.category_preview_summary
import com.github.libretube.shared.ui.resources.category_segments
import com.github.libretube.shared.ui.resources.category_selfpromo
import com.github.libretube.shared.ui.resources.category_selfpromo_summary
import com.github.libretube.shared.ui.resources.category_sponsor
import com.github.libretube.shared.ui.resources.category_sponsor_summary
import com.github.libretube.shared.ui.resources.color
import com.github.libretube.shared.ui.resources.contribute_to_dearrow
import com.github.libretube.shared.ui.resources.contribute_to_sponsorblock
import com.github.libretube.shared.ui.resources.dearrow
import com.github.libretube.shared.ui.resources.dearrow_summary
import com.github.libretube.shared.ui.resources.sb_custom_colors
import com.github.libretube.shared.ui.resources.sb_custom_colors_summary
import com.github.libretube.shared.ui.resources.sponsorblock
import com.github.libretube.shared.ui.resources.sponsorblock_notifications
import com.github.libretube.shared.ui.resources.sponsorblock_user_id

private val SponsorColor = ColorSetting("sponsor_color", 0xFF00D400.toInt())
private val SelfpromoColor = ColorSetting("selfpromo_color", 0xFFFFFF00.toInt())
private val InteractionColor = ColorSetting("interaction_color", 0xFFCC00FF.toInt())
private val IntroColor = ColorSetting("intro_color", 0xFF00FFFF.toInt())
private val OutroColor = ColorSetting("outro_color", 0xFF0202ED.toInt())
private val FillerColor = ColorSetting("filler_color", 0xFF7300FF.toInt())
private val MusicOfftopicColor = ColorSetting("music_offtopic_color", 0xFFFF9900.toInt())
private val PreviewColor = ColorSetting("preview_color", 0xFF008FD6.toInt())

internal fun sponsorBlockPage() =
    SettingsPage(
        title = Res.string.sponsorblock,
        sections =
            listOf(
                SettingsSection(null, sponsorBlockRows1()),
                SettingsSection(
                    Res.string.category_segments,
                    sponsorBlockRows2a() + sponsorBlockRows2b(),
                ),
            ),
    )

private fun sponsorBlockRows1() =
    listOf(
        SwitchRow(
            Res.string.sponsorblock,
            BooleanSetting("sb_enabled_key", true),
            stateSummary = true,
        ),
        SwitchRow(
            Res.string.sponsorblock_notifications,
            BooleanSetting("sb_notifications_key", true),
            stateSummary = true,
            dependsOn = Dependency(BooleanSetting("sb_enabled_key", true)),
        ),
        SwitchRow(
            Res.string.contribute_to_sponsorblock,
            BooleanSetting("sb_contribute_key", false),
            stateSummary = true,
        ),
        TextRow(
            Res.string.sponsorblock_user_id,
            StringSetting("sb_user_id", ""),
            dependsOn = Dependency(BooleanSetting("sb_contribute_key", false)),
        ),
        SwitchRow(
            Res.string.dearrow,
            BooleanSetting("dearrow", false),
            summary = Res.string.dearrow_summary,
        ),
        SwitchRow(
            Res.string.contribute_to_dearrow,
            BooleanSetting("dearrow_contribute_key", false),
            stateSummary = true,
        ),
        SwitchRow(
            Res.string.category_highlight,
            BooleanSetting("sb_highlights", true),
            summary = Res.string.category_highlight_summary,
        ),
        SwitchRow(
            Res.string.sb_custom_colors,
            BooleanSetting("sb_enable_custom_colors", false),
            summary = Res.string.sb_custom_colors_summary,
            dependsOn = Dependency(BooleanSetting("sb_enabled_key", true)),
        ),
    )

private fun sponsorBlockRows2a() =
    listOf(
        ChoiceRow(
            Res.string.category_sponsor,
            StringSetting("sponsor_category", "automatic"),
            SbSkipOptions,
            summary = Res.string.category_sponsor_summary,
        ),
        ColorRow(
            Res.string.color,
            SponsorColor,
            dependsOn = Dependency(BooleanSetting("sb_enable_custom_colors", false)),
        ),
        ChoiceRow(
            Res.string.category_selfpromo,
            StringSetting("selfpromo_category", "automatic"),
            SbSkipOptions,
            summary = Res.string.category_selfpromo_summary,
        ),
        ColorRow(
            Res.string.color,
            SelfpromoColor,
            dependsOn = Dependency(BooleanSetting("sb_enable_custom_colors", false)),
        ),
        ChoiceRow(
            Res.string.category_interaction,
            StringSetting("interaction_category", "off"),
            SbSkipOptions,
            summary = Res.string.category_interaction_summary,
        ),
        ColorRow(
            Res.string.color,
            InteractionColor,
            dependsOn = Dependency(BooleanSetting("sb_enable_custom_colors", false)),
        ),
        ChoiceRow(
            Res.string.category_intro,
            StringSetting("intro_category", "off"),
            SbSkipOptions,
            summary = Res.string.category_intro_summary,
        ),
        ColorRow(
            Res.string.color,
            IntroColor,
            dependsOn = Dependency(BooleanSetting("sb_enable_custom_colors", false)),
        ),
        ChoiceRow(
            Res.string.category_outro,
            StringSetting("outro_category", "off"),
            SbSkipOptions,
            summary = Res.string.category_outro_summary,
        ),
    )

private fun sponsorBlockRows2b() =
    listOf(
        ColorRow(
            Res.string.color,
            OutroColor,
            dependsOn = Dependency(BooleanSetting("sb_enable_custom_colors", false)),
        ),
        ChoiceRow(
            Res.string.category_filler,
            StringSetting("filler_category", "off"),
            SbSkipOptions,
            summary = Res.string.category_filler_summary,
        ),
        ColorRow(
            Res.string.color,
            FillerColor,
            dependsOn = Dependency(BooleanSetting("sb_enable_custom_colors", false)),
        ),
        ChoiceRow(
            Res.string.category_music_offtopic,
            StringSetting("music_offtopic_category", "off"),
            SbSkipOptions,
            summary = Res.string.category_music_offtopic_summary,
        ),
        ColorRow(
            Res.string.color,
            MusicOfftopicColor,
            dependsOn = Dependency(BooleanSetting("sb_enable_custom_colors", false)),
        ),
        ChoiceRow(
            Res.string.category_preview,
            StringSetting("preview_category", "off"),
            SbSkipOptions,
            summary = Res.string.category_preview_summary,
        ),
        ChoiceRow(
            Res.string.category_hook,
            StringSetting("hook_category", "off"),
            SbSkipOptions,
            summary = Res.string.category_hook_summary,
        ),
        ColorRow(
            Res.string.color,
            PreviewColor,
            dependsOn = Dependency(BooleanSetting("sb_enable_custom_colors", false)),
        ),
    )
