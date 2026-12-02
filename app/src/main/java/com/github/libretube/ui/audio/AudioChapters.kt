package com.github.libretube.ui.audio

import android.text.format.DateUtils
import androidx.activity.OnBackPressedCallback
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.lifecycle.ViewModelProvider
import com.github.libretube.shared.ui.player.PlayerPanel
import com.github.libretube.ui.activities.AbstractPlayerHostActivity
import com.github.libretube.ui.models.ChaptersViewModel
import com.github.libretube.ui.video.Chapters
import com.github.libretube.ui.video.mediaImages

private const val Height = 0.6f

/** The chapters over the lower part of the audio player, which leave its controls usable. */
internal class AudioChapters(
    private val activity: AbstractPlayerHostActivity,
    private val layer: AudioPlayerLayer,
) {
    var isOpen by mutableStateOf(false)
        private set

    private val model = ViewModelProvider(activity)[ChaptersViewModel::class.java]
    private val images = mediaImages(activity)

    private val back =
        object : OnBackPressedCallback(false) {
            override fun handleOnBackPressed() = close()
        }

    /** After the player's own Back, so that this is handled first. */
    fun attach() = activity.onBackPressedDispatcher.addCallback(back)

    fun toggle() {
        isOpen = !isOpen
    }

    fun close() {
        isOpen = false
    }

    /** @param isShown whether the player is shown in full, which it is unless it moves */
    @Composable
    fun Content(isShown: Boolean, modifier: Modifier = Modifier) {
        SideEffect { back.isEnabled = isShown && isOpen }
        if (!isShown || !isOpen) return
        val player = layer.session.connection?.player
        PlayerPanel(::close, modifier.fillMaxWidth().fillMaxHeight(Height)) {
            val seconds = (player?.duration ?: 0L) / DateUtils.SECOND_IN_MILLIS
            Chapters(model, images, seconds.coerceAtLeast(0)) { player?.seekTo(it) }
        }
    }
}
