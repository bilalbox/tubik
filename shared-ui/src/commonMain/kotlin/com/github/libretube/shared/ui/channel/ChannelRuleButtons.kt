package com.github.libretube.shared.ui.channel

import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.toggleableState
import androidx.compose.ui.state.ToggleableState
import com.github.libretube.shared.ui.resources.Res
import com.github.libretube.shared.ui.resources.ic_audio
import com.github.libretube.shared.ui.resources.ic_bell
import com.github.libretube.shared.ui.resources.ic_music_off
import com.github.libretube.shared.ui.resources.ic_notification
import com.github.libretube.shared.ui.resources.music_removal_channel_off
import com.github.libretube.shared.ui.resources.music_removal_channel_on
import com.github.libretube.shared.ui.resources.notifications
import org.jetbrains.compose.resources.painterResource
import org.jetbrains.compose.resources.stringResource

/** Only for subscriptions, and hidden like their button while the Allowlist is on. */
@Composable
internal fun NotificationButton(
    channelId: String,
    subscribe: SubscribeController,
    rules: ChannelRules,
) {
    val notifies = rules.notifies(channelId)
    val isSubscribed = subscribe.isSubscribed(channelId) == true
    if (notifies == null || !isSubscribed || !subscribe.canChange) return
    IconButton(
        { rules.toggleNotifications(channelId) },
        Modifier.semantics {
            role = Role.Switch
            toggleableState = ToggleableState(notifies)
        },
    ) {
        val icon = if (notifies) Res.drawable.ic_notification else Res.drawable.ic_bell
        Icon(painterResource(icon), stringResource(Res.string.notifications))
    }
}

/** The Channel Opt-Out. Hidden while Music Removal is off for all channels. */
@Composable
internal fun MusicRemovalButton(
    channelId: String,
    rules: ChannelRules,
    onChange: (removesMusic: Boolean) -> Unit,
) {
    val removesMusic = rules.removesMusic(channelId) ?: return
    IconButton({ rules.toggleMusicRemoval(channelId, onChange) }) {
        val (icon, label) =
            if (removesMusic) Res.drawable.ic_music_off to Res.string.music_removal_channel_on
            else Res.drawable.ic_audio to Res.string.music_removal_channel_off
        Icon(painterResource(icon), stringResource(label))
    }
}
