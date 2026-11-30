// Previews are only called by the generated screenshot tests; detekt recognizes @Preview itself but
// not multi-preview annotations.
@file:Suppress("UnusedPrivateFunction")

package com.github.libretube.shared.ui.subscriptions

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import com.github.libretube.api.obj.Subscription
import com.github.libretube.db.obj.SubscriptionGroup
import com.github.libretube.shared.ui.channel.ChannelInfo
import com.github.libretube.shared.ui.channel.ChannelRules
import com.github.libretube.shared.ui.channel.SubscribeController
import com.github.libretube.shared.ui.channel.SubscriptionStore
import com.github.libretube.shared.ui.feed.FeedGroups
import com.github.libretube.shared.ui.theme.PreviewScreens
import com.github.libretube.shared.ui.theme.TubikTheme
import com.github.libretube.util.AccessControl
import com.github.libretube.util.ChannelSettingSet
import com.github.libretube.util.InMemoryAccessControlStorage

private object PreviewListHost : SubscriptionListHost {
    override fun openChannel(channel: ChannelInfo) = Unit

    override fun showOptions(channel: ChannelInfo) = Unit

    override fun editGroup(group: SubscriptionGroup) = Unit

    override fun onMusicRemovalChanged(removesMusic: Boolean) = Unit
}

private object PreviewSubscriptions : SubscriptionStore {
    override suspend fun isSubscribed(channelId: String) = channelId != "stories"

    override suspend fun subscribe(channel: ChannelInfo) = Unit

    override suspend fun unsubscribe(channelId: String) = Unit
}

private val PreviewState =
    SubscriptionListState(
        listOf(
            Subscription("kids", "Science Kids", "avatar", false),
            Subscription("stories", "Story Time for the whole family", "avatar", false),
        ),
        FeedGroups(listOf(SubscriptionGroup("Kids", listOf("kids", "stories")))),
        group = 0,
        isLoading = false,
    )

@Composable
private fun PreviewList(isAllowlistOn: Boolean) {
    val scope = rememberCoroutineScope()
    val access = remember {
        AccessControl(
            InMemoryAccessControlStorage(allowlistEnabled = isAllowlistOn),
            { emptySet() },
        )
    }
    val subscribe = remember {
        SubscribeController(scope, access, { _, _ -> }, PreviewSubscriptions)
    }
    val rules = remember {
        ChannelRules(scope, access, { _, _ -> }, ChannelSettingSet({ "" }, {})) { true }
    }
    TubikTheme(isSystemInDarkTheme()) {
        // The content only: Robolectric never settles on a Compose dialog window.
        Surface(Modifier.fillMaxSize()) {
            SubscriptionListContent(
                PreviewState,
                subscribe,
                rules,
                PreviewListHost,
                null,
                SubscriptionListActions({}, {}, {}),
            )
        }
    }
}

@PreviewScreens @Composable private fun SubscriptionListPreview() = PreviewList(false)

/** Subscriptions can't be changed while the Allowlist is on. */
@PreviewScreens @Composable private fun SubscriptionListAllowlistPreview() = PreviewList(true)
