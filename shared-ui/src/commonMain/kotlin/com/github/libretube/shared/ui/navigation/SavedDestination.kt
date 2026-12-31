package com.github.libretube.shared.ui.navigation

import com.github.libretube.enums.PlaylistType
import com.github.libretube.shared.ui.settings.SettingsDestination

private const val NAME = 0
private const val FIRST = 1
private const val SECOND = 2

/** What is written into the state that outlives the process. */
internal fun Destination.save(): List<String> =
    when (this) {
        is Destination.Search -> listOf("search", query)
        is Destination.SearchResults -> listOf("results", query)
        Destination.Subscriptions -> listOf("subscriptions")
        Destination.Library -> listOf("library")
        Destination.Downloads -> listOf("downloads")
        Destination.WatchHistory -> listOf("history")
        is Destination.Settings -> listOf("settings", page.name)
        is Destination.Channel -> listOf("channel", id)
        is Destination.NamedChannel -> listOf("named_channel", name)
        is Destination.Playlist -> listOf("playlist", id, type.name)
    }

/** @return null if it was saved by another version of the app */
internal fun restoreDestination(saved: List<String>): Destination? {
    val first = saved.getOrNull(FIRST)
    return when (saved.getOrNull(NAME)) {
        "subscriptions" -> Destination.Subscriptions
        "library" -> Destination.Library
        "downloads" -> Destination.Downloads
        "history" -> Destination.WatchHistory
        "settings" ->
            SettingsDestination.entries.find { it.name == first }?.let(Destination::Settings)
        "search" -> first?.let(Destination::Search)
        "results" -> first?.let(Destination::SearchResults)
        "channel" -> first?.let(Destination::Channel)
        "named_channel" -> first?.let(Destination::NamedChannel)
        "playlist" -> {
            val type = PlaylistType.entries.find { it.name == saved.getOrNull(SECOND) }
            if (first != null && type != null) Destination.Playlist(first, type) else null
        }
        else -> null
    }
}
