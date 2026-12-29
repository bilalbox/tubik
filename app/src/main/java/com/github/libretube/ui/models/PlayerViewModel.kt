package com.github.libretube.ui.models

import androidx.lifecycle.MutableLiveData
import androidx.lifecycle.ViewModel
import androidx.media3.common.util.UnstableApi
import com.github.libretube.domain.SkipSegments

@UnstableApi
class PlayerViewModel : ViewModel() {

    val segments = MutableLiveData(SkipSegments())

    // this is only used to restore the subtitle after leaving PiP, the actual caption state
    // should always be read from the player's selected tracks!
    var currentCaptionId: String? = null
}
