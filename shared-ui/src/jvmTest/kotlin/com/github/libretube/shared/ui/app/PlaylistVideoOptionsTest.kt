package com.github.libretube.shared.ui.app

import com.github.libretube.shared.ui.browse.SheetItem
import com.github.libretube.shared.ui.resources.Res
import com.github.libretube.shared.ui.resources.remove_from_playlist
import com.github.libretube.shared.ui.resources.share
import org.junit.Assert.assertEquals
import org.junit.Test

class PlaylistVideoOptionsTest {
    private val share = SheetItem(Res.string.share) {}

    @Test
    fun `a video can be removed from an own playlist`() {
        var removed = 0
        val items = withRemove(listOf(share), isOwn = true) { removed++ }
        assertEquals(
            listOf(Res.string.share, Res.string.remove_from_playlist),
            items.map { it.title },
        )
        items.last().onSelect()
        assertEquals(1, removed)
    }

    @Test
    fun `a video can't be removed from a public playlist`() {
        assertEquals(listOf(share), withRemove(listOf(share), isOwn = false) {})
    }
}
