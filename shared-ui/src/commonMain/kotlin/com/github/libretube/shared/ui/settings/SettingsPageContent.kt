package com.github.libretube.shared.ui.settings

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import com.github.libretube.shared.ui.resources.Res
import com.github.libretube.shared.ui.resources.disabled
import com.github.libretube.shared.ui.resources.enabled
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
            item(key = "section-${title.key}") { SectionTitle(stringResource(title)) }
        }
        items(section.rows, key = { it.key }) { row ->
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
        val state = if (checked) Res.string.enabled else Res.string.disabled
        val summary = if (row.stateSummary) state else row.summary
        ToggleRow(
            title,
            summary?.let { stringResource(it) },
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
            if (row is ColorRow) {
                Box(
                    Modifier.size(24.dp)
                        .background(Color(controller.read(row.setting)), CircleShape),
                )
            } else if (row is ChoiceRow && row.summary != null) {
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
        is TextRow,
        is ColorRow,
        is ActionRow,
        is SwitchRow -> null
    }

/** The editor for [row], if it has one; color pickers and actions belong to the host. */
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
        is ColorRow,
        is ActionRow,
        is SwitchRow -> Unit
    }
}
