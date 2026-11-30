// Previews are only called by the generated screenshot tests; detekt recognizes @Preview itself but
// not multi-preview annotations.
@file:Suppress("UnusedPrivateFunction")

package com.github.libretube.shared.ui.search

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import com.github.libretube.api.obj.ContentItem
import com.github.libretube.api.obj.StreamItem
import com.github.libretube.shared.ui.browse.BrowseLayout
import com.github.libretube.shared.ui.browse.ChannelOptionsState
import com.github.libretube.shared.ui.browse.OptionsSheetContent
import com.github.libretube.shared.ui.browse.channelOptions
import com.github.libretube.shared.ui.browse.toSheetItem
import com.github.libretube.shared.ui.channel.ChannelInfo
import com.github.libretube.shared.ui.channel.SubscribeController
import com.github.libretube.shared.ui.channel.SubscriptionStore
import com.github.libretube.shared.ui.theme.PreviewScreens
import com.github.libretube.shared.ui.theme.TubikTheme
import com.github.libretube.util.AccessControl
import com.github.libretube.util.InMemoryAccessControlStorage

private object PreviewHost : SearchSuggestionsHost, SearchResultsHost {
    override fun search(query: String) = Unit

    override fun edit(query: String) = Unit

    override fun open(row: SearchRow) = Unit

    override fun openChannel(item: ContentItem) = Unit

    override fun showOptions(row: SearchRow) = Unit

    override fun details(item: ContentItem) = "1.2K views · 3 days ago"

    override fun formatCount(count: Long) = "1.2K"
}

private object PreviewStore : SubscriptionStore {
    override suspend fun isSubscribed(channelId: String) = channelId == "kids"

    override suspend fun subscribe(channel: ChannelInfo) = Unit

    override suspend fun unsubscribe(channelId: String) = Unit
}

private const val ShortVideo = 754L
private const val Halfway = 300_000L
private const val ManyVideos = 42L

private fun channel(id: String, name: String) =
    ContentItem(
        url = id,
        type = StreamItem.TYPE_CHANNEL,
        thumbnail = "avatar",
        name = name,
        subscribers = ManyVideos,
        videos = ManyVideos,
    )

private val PreviewRows =
    listOf(
        SearchRow(channel("kids", "Science Kids")),
        SearchRow(channel("stories", "Story Time for the whole family")),
        SearchRow(
            ContentItem(
                url = "video",
                type = StreamItem.TYPE_STREAM,
                thumbnail = "",
                title = "How planets form, and a title that needs more than two lines of text",
                uploaderName = "Science Kids",
                uploaderAvatar = "avatar",
                duration = ShortVideo,
            ),
            positionMillis = Halfway,
            isDownloaded = true,
        ),
        SearchRow(
            ContentItem(
                url = "playlist",
                type = StreamItem.TYPE_PLAYLIST,
                thumbnail = "",
                name = "Space lectures",
                uploaderName = "Science Kids",
                videos = ManyVideos,
            ),
        ),
    )

@Composable
private fun PreviewResults(state: SearchState, isAllowlistOn: Boolean = false) {
    val scope = rememberCoroutineScope()
    val subscribe = remember {
        val access = AccessControl(InMemoryAccessControlStorage(allowlistEnabled = isAllowlistOn))
        SubscribeController(scope, access, { _, _ -> }, PreviewStore)
    }
    TubikTheme(isSystemInDarkTheme()) {
        SearchResultsContent(
            state,
            subscribe,
            PreviewHost,
            BrowseLayout(),
            SearchActions({}, {}),
        )
    }
}

@PreviewScreens
@Composable
private fun SearchResultsPreview() =
    PreviewResults(
        SearchState(PreviewRows, correction = SearchCorrection("planets", isApplied = false)),
    )

/** With the Allowlist on there are no music filters and subscriptions can't be changed. */
@PreviewScreens
@Composable
private fun SearchResultsAllowlistPreview() =
    PreviewResults(
        SearchState(PreviewRows, filters = SearchFilter.entries.filter { !it.isMusic }),
        isAllowlistOn = true,
    )

@PreviewScreens
@Composable
private fun SearchFailedPreview() = PreviewResults(SearchState(hasFailed = true))

@PreviewScreens
@Composable
private fun SearchSuggestionsPreview() {
    TubikTheme(isSystemInDarkTheme()) {
        SearchSuggestionsContent(
            listOf(
                SuggestionRow("planets", isHistory = true),
                SuggestionRow("planets for kids", isHistory = false),
                SuggestionRow("planets and moons of the solar system explained", false),
            ),
            showsEmptyHistory = false,
            PreviewHost,
            {},
            BrowseLayout(),
        )
    }
}

@PreviewScreens
@Composable
private fun ChannelOptionsPreview() {
    val state = ChannelOptionsState(isSubscribed = true, isSeriesOnly = true, isAudioOnly = false)
    TubikTheme(isSystemInDarkTheme()) {
        // The content only: Robolectric never settles on a Compose dialog window.
        Surface(Modifier.fillMaxSize()) {
            OptionsSheetContent(
                "Science Kids",
                channelOptions(state).map { it.toSheetItem(state) {} },
            )
        }
    }
}
