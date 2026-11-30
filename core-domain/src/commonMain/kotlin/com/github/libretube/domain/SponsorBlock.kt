package com.github.libretube.domain

/** Fixed SponsorBlock behavior: every segment gets a Skip button and nothing skips by itself. */
object SponsorBlock {
    /** Marks a point of interest in the chapters; never skippable. */
    const val HIGHLIGHT_CATEGORY = "poi_highlight"

    val SKIPPABLE_CATEGORIES =
        listOf(
            "sponsor",
            "intro",
            "selfpromo",
            "interaction",
            "outro",
            "filler",
            "music_offtopic",
            "preview",
            "exclusive_access",
            "hook",
        )

    /** Categories requested from the SponsorBlock API. */
    val CATEGORIES = SKIPPABLE_CATEGORIES + HIGHLIGHT_CATEGORY
}
