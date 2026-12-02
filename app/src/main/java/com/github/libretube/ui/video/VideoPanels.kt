package com.github.libretube.ui.video

import android.text.format.DateUtils
import androidx.activity.OnBackPressedCallback
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import com.github.libretube.shared.ui.player.PlayerPanel
import com.github.libretube.shared.ui.video.CommentsContent
import com.github.libretube.ui.activities.AbstractPlayerHostActivity
import com.github.libretube.ui.controllers.PlayerVideoPage

internal enum class VideoPanel {
    COMMENTS,
    CHAPTERS,
}

/**
 * The comments or the chapters over a part of the player, which leave the video usable. Back closes
 * the replies first, then what is shown.
 */
internal class VideoPanels(
    private val activity: AbstractPlayerHostActivity,
    private val models: VideoModels,
    private val page: PlayerVideoPage,
) {
    var shown by mutableStateOf<VideoPanel?>(null)
        private set

    private val session
        get() = models.session

    private val comments = page.commentsHost(::closeComments)
    private val images = mediaImages(activity)

    private val back =
        object : OnBackPressedCallback(false) {
            override fun handleOnBackPressed() {
                if (shown == VideoPanel.COMMENTS && page.comments.repliedTo != null) {
                    page.comments.closeReplies()
                } else {
                    close()
                }
            }
        }

    /** Before the player's own Back, which is attached before. */
    fun attach() = activity.onBackPressedDispatcher.addCallback(back)

    fun detach() {
        back.remove()
        close()
    }

    /** Not while the Allowlist hides them. */
    fun openComments() {
        if (!page.details.state.canComment) return
        page.comments.open(session.videoId)
        shown = VideoPanel.COMMENTS
    }

    fun closeComments() {
        if (shown == VideoPanel.COMMENTS) shown = null
    }

    fun toggleChapters() {
        shown = if (shown == VideoPanel.CHAPTERS) null else VideoPanel.CHAPTERS
    }

    fun close() {
        shown = null
    }

    /** @param isShown whether the player is shown in full, which it is unless it moves */
    @Composable
    fun Content(isShown: Boolean, modifier: Modifier = Modifier) {
        SideEffect { back.isEnabled = isShown && shown != null }
        if (!isShown) return
        when (shown) {
            VideoPanel.COMMENTS ->
                PlayerPanel(::close, modifier) {
                    CommentsContent(comments, Modifier.navigationBarsPadding())
                }
            VideoPanel.CHAPTERS ->
                PlayerPanel(::close, modifier) {
                    val player = session.connection?.player
                    val seconds = (player?.duration ?: 0L) / DateUtils.SECOND_IN_MILLIS
                    Chapters(models.chapters, images, seconds.coerceAtLeast(0)) {
                        player?.seekTo(it)
                    }
                }
            null -> Unit
        }
    }
}
