// Previews are only called by the generated screenshot tests; detekt recognizes @Preview itself but
// not multi-preview annotations.
@file:Suppress("UnusedPrivateFunction")

package com.github.libretube.shared.ui.channel

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import com.github.libretube.api.obj.Channel
import com.github.libretube.api.obj.ChannelTab
import com.github.libretube.api.obj.ContentItem
import com.github.libretube.api.obj.StreamItem
import com.github.libretube.shared.ui.browse.BrowseLayout
import com.github.libretube.shared.ui.search.SearchRow
import com.github.libretube.shared.ui.theme.PreviewScreens
import com.github.libretube.shared.ui.theme.TubikTheme
import com.github.libretube.util.AccessControl
import com.github.libretube.util.ChannelSettingSet
import com.github.libretube.util.InMemoryAccessControlStorage

private const val ChannelId = "kids"
private const val ShortVideo = 754L
private const val Halfway = 300_000L

private object PreviewChannelHost : ChannelHost {
    override fun open(row: SearchRow) = Unit

    override fun openChannel(item: ContentItem) = Unit

    override fun showOptions(row: SearchRow) = Unit

    override fun showChannelOptions(details: ChannelDetails) = Unit

    override fun showImage(url: String) = Unit

    override fun copy(text: String) = Unit

    override fun openLink(url: String) = Unit

    override fun onMusicRemovalChanged(removesMusic: Boolean) = Unit

    override fun details(item: ContentItem) = "1.2K views · 3 days ago"

    override fun formatCount(count: Long) = "1.2K"
}

private object PreviewSubscriptions : SubscriptionStore {
    override suspend fun isSubscribed(channelId: String) = true

    override suspend fun subscribe(channel: ChannelInfo) = Unit

    override suspend fun unsubscribe(channelId: String) = Unit
}

private val PreviewDetails =
    ChannelDetails(
        ChannelId,
        Channel(
            ChannelId,
            "Science Kids",
            avatarUrl = "avatar",
            description =
                "Experiments for curious children, explained step by step by people who know " +
                    "what they are doing. More at https://example.com every Friday.",
            subscriberCount = 1,
            verified = true,
        ),
        listOf("videos", "shorts", "playlists", "community").map { ChannelTab(it, "") },
    )

private val PreviewRows =
    listOf(
        SearchRow(
            ContentItem(
                url = "video",
                type = StreamItem.TYPE_STREAM,
                thumbnail = "",
                title = "How planets form, and a title that needs more than two lines of text",
                uploaderName = "Science Kids",
                uploaderUrl = ChannelId,
                duration = ShortVideo,
            ),
            positionMillis = Halfway,
            isDownloaded = true,
        ),
        SearchRow(
            ContentItem(
                url = "guest",
                type = StreamItem.TYPE_STREAM,
                thumbnail = "",
                title = "Volcanoes",
                uploaderName = "Story Time",
                uploaderUrl = "stories",
                duration = ShortVideo,
            ),
        ),
    )

@Composable
private fun PreviewChannel(
    state: ChannelState,
    storage: InMemoryAccessControlStorage = InMemoryAccessControlStorage(),
) {
    val scope = rememberCoroutineScope()
    val access = remember { AccessControl(storage, { setOf(ChannelId) }) }
    val subscribe = remember {
        SubscribeController(scope, access, { _, _ -> }, PreviewSubscriptions)
    }
    val rules = remember {
        ChannelRules(scope, access, { _, _ -> }, ChannelSettingSet({ "" }, {})) { true }
    }
    TubikTheme(isSystemInDarkTheme()) {
        ChannelContent(
            state,
            ChannelTabState(PreviewRows),
            subscribe,
            rules,
            PreviewChannelHost,
            BrowseLayout(),
            ChannelUiActions({}, {}, {}),
        )
    }
}

@PreviewScreens
@Composable
private fun ChannelPreview() = PreviewChannel(ChannelState(PreviewDetails))

/** The Channel Opt-Out is on. */
@PreviewScreens
@Composable
private fun ChannelOptOutPreview() =
    PreviewChannel(
        ChannelState(PreviewDetails),
        InMemoryAccessControlStorage(musicRemovalDisabledChannels = setOf(ChannelId)),
    )

/** Subscriptions can't be changed while the Allowlist is on. */
@PreviewScreens
@Composable
private fun ChannelAllowlistPreview() =
    PreviewChannel(
        ChannelState(PreviewDetails),
        InMemoryAccessControlStorage(allowlistEnabled = true),
    )

@PreviewScreens
@Composable
private fun ChannelNotAllowedPreview() = PreviewChannel(ChannelState(isNotAllowed = true))
