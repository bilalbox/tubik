package com.github.libretube.shared.ui.settings

import org.jetbrains.compose.resources.StringResource

/** Defaults that depend on the device, supplied by the host. */
data class PlatformDefaults(
    val orientation: String,
    val gridColumns: String,
    val gridColumnsLandscape: String,
)

data class Option(val value: String, val label: StringResource? = null, val text: String = value)

sealed interface Options {
    data class Fixed(val items: List<Option>) : Options {
        constructor(vararg items: Option) : this(items.toList())
    }

    /** Supplied by the host, e.g. installed languages. */
    data object Platform : Options
}

sealed interface SettingsRow {
    val title: StringResource
    val key: String
    val summary: StringResource?
    val dependsOn: Dependency?
}

data class SwitchRow(
    override val title: StringResource,
    val setting: BooleanSetting,
    override val summary: StringResource? = null,
    /** Shows Enabled/Disabled instead of a fixed summary. */
    val stateSummary: Boolean = false,
    override val dependsOn: Dependency? = null,
) : SettingsRow {
    override val key
        get() = setting.key
}

data class ChoiceRow(
    override val title: StringResource,
    val setting: StringSetting,
    val options: Options,
    override val summary: StringResource? = null,
    override val dependsOn: Dependency? = null,
) : SettingsRow {
    override val key
        get() = setting.key
}

data class SliderRow(
    override val title: StringResource,
    val setting: FloatTextSetting,
    override val summary: StringResource? = null,
    override val dependsOn: Dependency? = null,
) : SettingsRow {
    override val key
        get() = setting.key
}

data class NumberRow(
    override val title: StringResource,
    val setting: IntTextSetting,
    override val summary: StringResource? = null,
    override val dependsOn: Dependency? = null,
) : SettingsRow {
    override val key
        get() = setting.key
}

data class TextRow(
    override val title: StringResource,
    val setting: StringSetting,
    override val summary: StringResource? = null,
    override val dependsOn: Dependency? = null,
) : SettingsRow {
    override val key
        get() = setting.key
}

data class TimeRow(
    override val title: StringResource,
    val setting: StringSetting,
    override val summary: StringResource? = null,
    override val dependsOn: Dependency? = null,
) : SettingsRow {
    override val key
        get() = setting.key
}

data class ColorRow(
    override val title: StringResource,
    val setting: ColorSetting,
    override val summary: StringResource? = null,
    override val dependsOn: Dependency? = null,
) : SettingsRow {
    override val key
        get() = setting.key
}

/** Opens something; stores nothing itself. */
data class ActionRow(
    override val title: StringResource,
    override val key: String,
    override val summary: StringResource? = null,
    override val dependsOn: Dependency? = null,
) : SettingsRow

data class SettingsSection(val title: StringResource?, val rows: List<SettingsRow>)

data class SettingsPage(val title: StringResource, val sections: List<SettingsSection>)
