package com.github.libretube.ui.browse

import com.github.libretube.api.SubscriptionHelper
import com.github.libretube.shared.ui.channel.ChannelInfo
import com.github.libretube.shared.ui.channel.SubscriptionStore

/** Goes through [SubscriptionHelper], which tells the feed about every change. */
object AppSubscriptionStore : SubscriptionStore {
    override suspend fun isSubscribed(channelId: String) =
        SubscriptionHelper.isSubscribed(channelId) == true

    override suspend fun subscribe(channel: ChannelInfo) =
        SubscriptionHelper.subscribe(
            channel.id,
            channel.name,
            channel.avatarUrl,
            channel.isVerified,
        )

    override suspend fun unsubscribe(channelId: String) = SubscriptionHelper.unsubscribe(channelId)
}
