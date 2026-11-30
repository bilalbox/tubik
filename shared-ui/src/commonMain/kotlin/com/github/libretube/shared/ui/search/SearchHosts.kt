package com.github.libretube.shared.ui.search

import com.github.libretube.api.obj.ContentItem
import com.github.libretube.shared.ui.channel.ChannelInfo

/** Where search suggestions lead to. */
interface SearchSuggestionsHost {
    /** Searches for [query]. */
    fun search(query: String)

    /** Puts [query] into the search field to be changed there. */
    fun edit(query: String)
}

/** Where rows of videos, channels and playlists lead to. */
interface RowHost {
    fun open(row: SearchRow)

    fun openChannel(item: ContentItem)

    fun showOptions(row: SearchRow)

    /** Views and upload date, e.g. "1.2K views · 3 days ago". */
    fun details(item: ContentItem): String

    /** A large number in few characters, e.g. "1.2K". */
    fun formatCount(count: Long): String
}

/** Where search results lead to. */
interface SearchResultsHost : RowHost {
    fun search(query: String)
}

internal fun ContentItem.toChannelInfo(id: String) =
    ChannelInfo(id, name.orEmpty(), thumbnail, uploaderVerified == true)
