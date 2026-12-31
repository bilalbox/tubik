package com.github.libretube.shared.ui.subscriptions

import com.github.libretube.shared.ui.browse.SheetItem
import com.github.libretube.shared.ui.channel.ChannelInfo
import com.github.libretube.shared.ui.channel.ChannelRules
import com.github.libretube.shared.ui.channel.SubscribeController
import com.github.libretube.shared.ui.resources.Res
import com.github.libretube.shared.ui.resources.enabled
import com.github.libretube.shared.ui.resources.ic_close
import com.github.libretube.shared.ui.resources.ic_music_off
import com.github.libretube.shared.ui.resources.music_removal_title
import com.github.libretube.shared.ui.resources.off
import com.github.libretube.shared.ui.resources.unsubscribe

/**
 * What can be done with a subscription that may need the Parent PIN. Missing is what can't be
 * changed right now, as while the Allowlist is on.
 */
internal fun protectedChannelItems(
    channel: ChannelInfo,
    subscribe: SubscribeController,
    rules: ChannelRules,
    onMusicRemovalChanged: (removesMusic: Boolean) -> Unit,
): List<SheetItem> {
    val musicRemoval =
        rules.removesMusic(channel.id)?.let { removesMusic ->
            SheetItem(
                Res.string.music_removal_title,
                Res.drawable.ic_music_off,
                if (removesMusic) Res.string.enabled else Res.string.off,
            ) {
                rules.toggleMusicRemoval(channel.id, onMusicRemovalChanged)
            }
        }
    val canUnsubscribe = subscribe.canChange && subscribe.isSubscribed(channel.id) == true
    val unsubscribe =
        SheetItem(Res.string.unsubscribe, Res.drawable.ic_close) { subscribe.toggle(channel) }
    return listOfNotNull(musicRemoval, unsubscribe.takeIf { canUnsubscribe })
}
