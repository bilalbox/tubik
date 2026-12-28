package com.github.libretube.shared.ui.video

import com.github.libretube.api.obj.StreamItem
import com.github.libretube.shared.ui.browse.MediaImages
import com.github.libretube.shared.ui.channel.SubscribeController

/** Where what is shown about a video leads to. */
interface VideoHost {
    val format: VideoFormat

    /** Any link: a time of the current video, another video, or something outside the app. */
    fun openLink(url: String)

    fun openChannel(url: String?)

    fun search(tag: String)

    fun openVideo(item: StreamItem)

    fun showOptions(item: StreamItem)

    fun openComments()

    fun copy(text: String)
}

/** How numbers and dates are written. */
interface VideoFormat {
    fun formatCount(count: Long): String

    fun formatFullCount(count: Long): String

    /** How long ago something was. */
    fun formatAge(millis: Long): String

    fun formatDate(millis: Long): String

    /** Who uploaded a video, when, and how often it was viewed. */
    fun details(item: StreamItem): String
}

/**
 * @property enterPip null if there is no picture-in-picture
 * @property isAudioOnly whether only the audio plays on this page, which then offers [playVideo]
 */
class VideoButtons(
    val share: () -> Unit,
    val download: () -> Unit,
    val save: () -> Unit,
    val playAudio: () -> Unit,
    val enterPip: (() -> Unit)?,
    val takeScreenshot: () -> Unit,
    val playVideo: () -> Unit = {},
    val isAudioOnly: () -> Boolean = { false },
)

class VideoPageHost(
    val controller: VideoDetailsController,
    val subscribe: SubscribeController,
    val video: VideoHost,
    val buttons: VideoButtons,
    val images: MediaImages?,
)
