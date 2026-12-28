package com.github.libretube.services

import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.trackselection.DefaultTrackSelector
import com.github.libretube.extensions.updateParameters
import com.github.libretube.helpers.PlayerHelper

/** Shows the captions of [player] called [captionId], or none if there are no such captions. */
@OptIn(UnstableApi::class)
internal fun DefaultTrackSelector.showCaption(player: Player, captionId: String?) {
    val caption = PlayerHelper.getCaptionTracks(player).firstOrNull { it.id == captionId }
    updateParameters {
        if (caption != null) {
            setPreferredTextRoleFlags(caption.roleFlags)
            setPreferredTextLanguage(caption.language)
        }
        setTrackTypeDisabled(C.TRACK_TYPE_TEXT, caption == null)
    }
}
