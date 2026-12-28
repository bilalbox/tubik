package com.github.libretube.shared.ui.settings

import com.github.libretube.domain.settings.BooleanSetting
import com.github.libretube.domain.settings.Dependency
import com.github.libretube.domain.settings.FloatTextSetting
import com.github.libretube.domain.settings.IntTextSetting
import com.github.libretube.domain.settings.StringSetting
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

/** Opens something; stores nothing itself. */
data class ActionRow(
    override val title: StringResource,
    override val key: String,
    override val summary: StringResource? = null,
    override val dependsOn: Dependency? = null,
) : SettingsRow

data class SettingsSection(val title: StringResource?, val rows: List<SettingsRow>)

/** Whether [row] does something in this app. */
private fun SettingsHost.supports(row: SettingsRow): Boolean =
    if (row is ActionRow) canRun(SettingsAction(row.key))
    else supportedSettings.any { it.key == row.key }

data class SettingsPage(val title: StringResource, val sections: List<SettingsSection>) {
    /** Only the rows the app honours. A section left on its own needs no title of its own. */
    fun supportedBy(host: SettingsHost): SettingsPage {
        val kept =
            sections
                .map { it.copy(rows = it.rows.filter(host::supports)) }
                .filter { it.rows.isNotEmpty() }
        val isReducedToOne = kept.size == 1 && sections.size > 1
        return copy(sections = if (isReducedToOne) kept.map { it.copy(title = null) } else kept)
    }
}
