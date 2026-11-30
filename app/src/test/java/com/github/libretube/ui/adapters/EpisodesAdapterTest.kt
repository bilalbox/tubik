package com.github.libretube.ui.adapters

import android.view.ContextThemeWrapper
import android.widget.FrameLayout
import com.github.libretube.R
import com.github.libretube.api.obj.StreamItem
import com.github.libretube.helpers.PreferenceHelper
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment

@RunWith(RobolectricTestRunner::class)
class EpisodesAdapterTest {
    private val events = mutableListOf<String>()
    private val episodes = listOf("first", "second").map { StreamItem(url = "/watch?v=$it") }
    private val adapter =
        EpisodesAdapter(
            onOpen = { events += "open ${it.url}" },
            onListen = { events += "listen ${it.url}" },
            onLongClick = { events += "options ${it.url}" },
        )

    @Before fun setUp() = PreferenceHelper.initialize(RuntimeEnvironment.getApplication())

    private fun row(): EpisodeViewHolder {
        val context = ContextThemeWrapper(RuntimeEnvironment.getApplication(), R.style.Theme_Red)
        return adapter.onCreateViewHolder(FrameLayout(context), 0)
    }

    @Test
    fun `a row opens, plays and shows options for its own episode`() {
        val row = row()
        row.bind(episodes[1])
        row.binding.root.performClick()
        row.binding.episodePlay.performClick()
        assertTrue(row.binding.root.performLongClick())

        val url = episodes[1].url
        assertEquals(listOf("open $url", "listen $url", "options $url"), events)
    }

    @Test
    fun `a reused row acts on the new episode`() {
        val row = row()
        row.bind(episodes[0])
        row.bind(episodes[1])
        row.binding.root.performLongClick()
        assertEquals(listOf("options ${episodes[1].url}"), events)
    }

    private fun EpisodeViewHolder.bind(episode: StreamItem) = adapter.bind(this, episode)
}
