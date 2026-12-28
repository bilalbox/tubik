package com.github.libretube.shared.ui.settings

import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import com.github.libretube.domain.settings.SettingValue
import kotlin.math.roundToInt
import org.jetbrains.compose.resources.stringResource

internal fun LazyListScope.settingsPage(
    page: SettingsPage,
    controller: SettingsController,
    options: (ChoiceRow) -> List<Option>,
    onOpen: (SettingsRow) -> Unit,
) {
    for (section in page.sections) {
        section.title?.let { title ->
            item(key = "section-${title.key}", contentType = "section") {
                SectionTitle(stringResource(title))
            }
        }
        items(section.rows, key = { it.key }, contentType = { "setting" }) { row ->
            SettingRow(row, controller, options, onOpen)
        }
    }
}

@Composable
private fun SettingRow(
    row: SettingsRow,
    controller: SettingsController,
    options: (ChoiceRow) -> List<Option>,
    onOpen: (SettingsRow) -> Unit,
) {
    val title = stringResource(row.title)
    val enabled = controller.isEnabled(row)
    if (row is SwitchRow) {
        val checked = controller.read(row.setting)
        ToggleRow(
            title,
            row.summary?.let { stringResource(it) },
            checked,
            { controller.write(row.setting, it) },
            enabled = enabled,
        )
    } else {
        ClickableRow(
            title,
            row.summary?.let { stringResource(it) } ?: valueText(row, controller, options),
            { onOpen(row) },
            enabled = enabled,
        ) {
            if ((row is ChoiceRow || row is TextRow) && row.summary != null) {
                Text(valueText(row, controller, options).orEmpty())
            }
        }
    }
}

@Composable
private fun valueText(
    row: SettingsRow,
    controller: SettingsController,
    options: (ChoiceRow) -> List<Option>,
): String? =
    when (row) {
        is ChoiceRow -> {
            val value = controller.read(row.setting)
            options(row).firstOrNull { it.value == value }?.displayName()
        }
        is SliderRow -> controller.read(row.setting).roundToInt().toString()
        is NumberRow -> controller.read(row.setting).toString()
        is TimeRow -> controller.read(row.setting)
        is TextRow -> controller.read(row.setting).takeIf { it.isNotBlank() }
        is ActionRow,
        is SwitchRow -> null
    }

/** The editor for [row], if it has one; actions belong to the host. */
@Composable
internal fun SettingEditor(
    row: SettingsRow,
    controller: SettingsController,
    options: (ChoiceRow) -> List<Option>,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val title = stringResource(row.title)

    fun <V> save(setting: SettingValue<V>): (V) -> Unit = {
        controller.write(setting, it)
        onDismiss()
    }
    when (row) {
        is ChoiceRow ->
            ChoiceDialog(
                title,
                options(row),
                controller.read(row.setting),
                save(row.setting),
                onDismiss,
                modifier,
            )
        is SliderRow ->
            SliderDialog(
                title,
                row.setting,
                controller.read(row.setting),
                save(row.setting),
                onDismiss,
                modifier,
            )
        is NumberRow -> {
            val write = save(row.setting)
            val current = controller.read(row.setting).toString()
            TextDialog(title, current, { write(it.toInt()) }, onDismiss, modifier, isNumber = true)
        }
        is TextRow ->
            TextDialog(title, controller.read(row.setting), save(row.setting), onDismiss, modifier)
        is TimeRow ->
            TimeDialog(title, controller.read(row.setting), save(row.setting), onDismiss, modifier)
        is ActionRow,
        is SwitchRow -> Unit
    }
}
