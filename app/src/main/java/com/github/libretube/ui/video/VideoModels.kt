package com.github.libretube.ui.video

import androidx.lifecycle.ViewModelProvider
import com.github.libretube.ui.base.BaseActivity
import com.github.libretube.ui.models.ChaptersViewModel
import com.github.libretube.ui.models.CommonPlayerViewModel
import com.github.libretube.ui.models.PlayerViewModel

/** What the video player shares with the sheets over it. */
@androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
internal class VideoModels(activity: BaseActivity) {
    private val provider = ViewModelProvider(activity)
    val session = provider[VideoSession::class.java]
    val common = provider[CommonPlayerViewModel::class.java]
    val chapters = provider[ChaptersViewModel::class.java]

    val player = provider[PlayerViewModel::class.java]
}
