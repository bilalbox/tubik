package com.github.libretube.shared.ui.dialogs

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.github.libretube.enums.ShareObjectType
import com.github.libretube.shared.ui.resources.Res
import com.github.libretube.shared.ui.resources.cancel
import com.github.libretube.shared.ui.resources.copy_tooltip
import com.github.libretube.shared.ui.resources.share
import com.github.libretube.shared.ui.resources.share_with_time
import com.github.libretube.shared.ui.resources.time_code
import org.jetbrains.compose.resources.stringResource

/**
 * @param seconds where the video is, which may become known while this is shown
 * @param onTime whether the link includes the time, which is remembered for the next time
 */
@Composable
fun ShareDialog(
    target: ShareTarget,
    seconds: Long,
    withTime: Boolean,
    onTime: (Boolean) -> Unit,
    onCopy: (link: String) -> Unit,
    onShare: (link: String) -> Unit,
    onDismiss: () -> Unit,
) {
    var hasTime by rememberSaveable { mutableStateOf(withTime) }
    var time by rememberSaveable(seconds) { mutableStateOf(seconds.toString()) }
    val isVideo = target.type == ShareObjectType.VIDEO
    val link = target.link(time.takeIf { isVideo && hasTime })
    AlertDialog(
        onDismiss,
        {
            TextButton(
                {
                    onDismiss()
                    onShare(link)
                },
            ) {
                Text(stringResource(Res.string.share))
            }
        },
        dismissButton = { TextButton(onDismiss) { Text(stringResource(Res.string.cancel)) } },
        title = { Text(stringResource(Res.string.share)) },
        text = {
            ShareContent(
                isVideo,
                hasTime,
                {
                    hasTime = it
                    onTime(it)
                },
                time,
                { time = it.filter(Char::isDigit) },
                link,
            ) {
                onCopy(link)
            }
        },
    )
}

@Composable
internal fun ShareContent(
    isVideo: Boolean,
    hasTime: Boolean,
    onTime: (Boolean) -> Unit,
    time: String,
    onTimeChange: (String) -> Unit,
    link: String,
    onCopy: () -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        if (isVideo) {
            TimeSwitch(hasTime, onTime)
            if (hasTime) {
                OutlinedTextField(
                    time,
                    onTimeChange,
                    Modifier.fillMaxWidth(),
                    label = { Text(stringResource(Res.string.time_code)) },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    singleLine = true,
                )
            }
        }
        LinkCard(link, onCopy)
    }
}

@Composable
private fun TimeSwitch(isOn: Boolean, onChange: (Boolean) -> Unit) {
    Row(
        Modifier.fillMaxWidth().toggleable(isOn, role = Role.Switch, onValueChange = onChange),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(stringResource(Res.string.share_with_time), Modifier.weight(1f))
        Switch(isOn, onCheckedChange = null)
    }
}

@Composable
private fun LinkCard(link: String, onCopy: () -> Unit) {
    Card(Modifier.fillMaxWidth()) {
        Row(Modifier.padding(start = 12.dp), verticalAlignment = Alignment.CenterVertically) {
            SelectionContainer(Modifier.weight(1f)) { Text(link) }
            TextButton(onCopy) { Text(stringResource(Res.string.copy_tooltip)) }
        }
    }
}
