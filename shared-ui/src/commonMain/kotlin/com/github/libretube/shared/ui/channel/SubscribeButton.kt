package com.github.libretube.shared.ui.channel

import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Modifier
import com.github.libretube.shared.ui.resources.Res
import com.github.libretube.shared.ui.resources.subscribe
import com.github.libretube.shared.ui.resources.undo
import com.github.libretube.shared.ui.resources.unsubscribe
import com.github.libretube.shared.ui.resources.unsubscribe_snackbar_message
import org.jetbrains.compose.resources.stringResource

/** Hidden while the Allowlist is on, and until it is known whether the channel is subscribed. */
@Composable
fun SubscribeButton(
    channel: ChannelInfo,
    controller: SubscribeController,
    modifier: Modifier = Modifier,
) {
    LaunchedEffect(channel.id) { controller.load(channel.id) }
    if (!controller.canChange) return
    when (controller.isSubscribed(channel.id)) {
        true ->
            OutlinedButton({ controller.toggle(channel) }, modifier) {
                Text(stringResource(Res.string.unsubscribe))
            }
        false ->
            FilledTonalButton({ controller.toggle(channel) }, modifier) {
                Text(stringResource(Res.string.subscribe))
            }
        null -> Unit
    }
}

/** Offers to undo unsubscribing from a channel. */
@Composable
fun UndoUnsubscribe(controller: SubscribeController, snackbar: SnackbarHostState) {
    val channel = controller.undoable ?: return
    val message = stringResource(Res.string.unsubscribe_snackbar_message, channel.name)
    val undo = stringResource(Res.string.undo)
    LaunchedEffect(channel) {
        val result = snackbar.showSnackbar(message, undo, duration = SnackbarDuration.Short)
        if (result == SnackbarResult.ActionPerformed) controller.undo()
        else controller.onUndoDismissed(channel)
    }
}
