// Previews are only called by the generated screenshot tests; detekt recognizes @Preview itself but
// not multi-preview annotations.
@file:Suppress("UnusedPrivateFunction")

package com.github.libretube.shared.ui.feed

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import com.github.libretube.api.obj.StreamItem
import com.github.libretube.db.obj.SubscriptionGroup
import com.github.libretube.repo.FeedProgress
import com.github.libretube.shared.ui.browse.BrowseLayout
import com.github.libretube.shared.ui.navigation.Navigator
import com.github.libretube.shared.ui.navigation.ScreenAction
import com.github.libretube.shared.ui.navigation.ScreenPinState
import com.github.libretube.shared.ui.navigation.SearchBarHost
import com.github.libretube.shared.ui.navigation.SearchBarState
import com.github.libretube.shared.ui.navigation.TabBar
import com.github.libretube.shared.ui.navigation.TopBar
import com.github.libretube.shared.ui.navigation.TopBarActions
import com.github.libretube.shared.ui.navigation.TopBarScreen
import com.github.libretube.shared.ui.navigation.TubikScaffold
import com.github.libretube.shared.ui.navigation.TubikTab
import com.github.libretube.shared.ui.resources.Res
import com.github.libretube.shared.ui.resources.channels
import com.github.libretube.shared.ui.resources.ic_filter_sort
import com.github.libretube.shared.ui.resources.ic_person
import com.github.libretube.shared.ui.resources.subscriptions
import com.github.libretube.shared.ui.resources.tooltip_filter
import com.github.libretube.shared.ui.theme.PreviewScreens
import com.github.libretube.shared.ui.theme.TubikTheme

private object PreviewHost : FeedHost {
    override fun open(item: StreamItem) = Unit

    override fun listen(item: StreamItem) = Unit

    override fun openChannel(item: StreamItem) = Unit

    override fun showOptions(item: StreamItem) = Unit

    override fun editGroups() = Unit

    override fun playGroup(group: Int) = Unit

    override fun refresh() = Unit

    override fun details(item: StreamItem) = "${item.uploaderName} · 1.2K views · 3 days ago"

    override suspend fun label(videoId: String): VideoLabelKind? = null
}

private fun row(title: String, duration: Long, position: Long? = null, series: String? = null) =
    FeedRow(
        StreamItem(
            url = title,
            title = title,
            uploaderName = "Science Kids",
            uploaderAvatar = "avatar",
            duration = duration,
            seriesName = series,
        ),
        position,
    )

private const val ShortVideo = 754L
private const val LoadedChannels = 5
private const val AllChannels = 20
private const val Halfway = 300_000L
private const val LongVideo = 5025L

private val PreviewRows =
    FeedRows(
        listOf(
            row("How planets form", ShortVideo, position = Halfway, series = "Space lectures"),
            row("A long title that has to be cut off after two lines on every screen", LongVideo),
            row("Live from the observatory", -1),
            row("Seen before", ShortVideo, position = Long.MAX_VALUE),
        ),
        caughtUpIndex = 2,
        hasUngrouped = true,
        isLoaded = true,
    )

private val PreviewGroups =
    FeedGroups(listOf("Science", "Stories").map { SubscriptionGroup(it, emptyList()) })

@Composable
private fun PreviewFeed(
    rows: FeedRows,
    choices: FeedChoices = FeedChoices(),
    loading: FeedLoading = FeedLoading(),
) {
    TubikTheme(isSystemInDarkTheme()) {
        FeedContent(
            FeedState(rows, choices, PreviewGroups, loading),
            PreviewHost,
            BrowseLayout(cardColumns = 3),
            FeedActions({}, {}),
        )
    }
}

@PreviewScreens
@Composable
private fun SubscriptionsPreview() =
    PreviewFeed(
        PreviewRows,
        loading =
            FeedLoading(isLoading = true, progress = FeedProgress(LoadedChannels, AllChannels)),
    )

@PreviewScreens
@Composable
private fun EpisodesPreview() = PreviewFeed(PreviewRows, FeedChoices(episodes = true, group = 0))

/** What the Allowlist leaves when nothing in the feed belongs to an Allowed Channel. */
@PreviewScreens
@Composable
private fun SubscriptionsEmptyPreview() = PreviewFeed(FeedRows(isLoaded = true))

@PreviewScreens
@Composable
private fun FeedFiltersPreview() {
    TubikTheme(isSystemInDarkTheme()) {
        // The content only: Robolectric never settles on a Compose dialog window.
        Surface(Modifier.fillMaxSize()) { FeedFilterContent(FeedChoices(hideWatched = true), {}) }
    }
}

private val NoSearch =
    object : SearchBarHost {
        override fun openLink(query: String) = false

        override fun remember(query: String) = Unit
    }

/** With everything around it, as the app starts. */
@PreviewScreens
@Composable
private fun StartPreview() {
    val screen =
        TopBarScreen(
            Res.string.subscriptions,
            actions =
                listOf(
                    ScreenAction(Res.string.channels, Res.drawable.ic_person) {},
                    ScreenAction(Res.string.tooltip_filter, Res.drawable.ic_filter_sort) {},
                ),
        )
    val search = remember { SearchBarState(Navigator(TubikTab.SUBSCRIPTIONS), NoSearch) }
    TubikTheme(isSystemInDarkTheme()) {
        TubikScaffold(
            TabBar(TubikTab.SUBSCRIPTIONS) {},
            topBar = {
                TopBar(search, screen, ScreenPinState(isEnabled = true), TopBarActions({}, {}, {}))
            },
        ) { padding, _ ->
            Box(Modifier.padding(padding)) {
                PreviewFeed(PreviewRows, FeedChoices(), FeedLoading())
            }
        }
    }
}
