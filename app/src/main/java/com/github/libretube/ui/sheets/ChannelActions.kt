package com.github.libretube.ui.sheets

import android.util.Log
import android.widget.Toast
import com.github.libretube.R
import com.github.libretube.enums.ShareObjectType
import com.github.libretube.helpers.BackgroundHelper
import com.github.libretube.helpers.NavigationHelper
import com.github.libretube.parcelable.PlayerData
import com.github.libretube.shared.ui.app.ChannelActionCallbacks
import com.github.libretube.shared.ui.app.ChannelActionsPort
import com.github.libretube.shared.ui.app.ChannelRef
import com.github.libretube.shared.ui.app.DefaultChannelActions
import com.github.libretube.shared.ui.dialogs.ShareTarget
import com.github.libretube.ui.base.ActivityDialog
import com.github.libretube.ui.base.BaseActivity

/** What the options of a channel do. */
class ChannelActions(
    activity: BaseActivity,
    channelId: String,
    channelName: String?,
    channelAvatar: String?,
    isSubscribed: Boolean,
    onAddToGroup: () -> Unit,
) :
    ChannelActionsPort by DefaultChannelActions(
        channel = ChannelRef(channelId, channelName, channelAvatar),
        isSubscribed = isSubscribed,
        callbacks =
            ChannelActionCallbacks(
                onShare = { ref ->
                    activity.dialogs.show(
                        ActivityDialog.Share(
                            ShareTarget(ShareObjectType.CHANNEL, ref.id),
                            ref.name,
                            ref.avatarUrl,
                        ),
                    )
                },
                onPlayLatest = { videoId, chId, audioOnly ->
                    val data = PlayerData(videoId = videoId, channelId = chId)
                    if (audioOnly) {
                        BackgroundHelper.playOnBackground(activity, data)
                    } else {
                        NavigationHelper.navigateVideo(activity, data)
                    }
                },
                onAddToGroup = onAddToGroup,
                onFeedScopeChanged = { seriesOnly ->
                    val message =
                        if (seriesOnly) R.string.feed_scope_series_only_on
                        else R.string.feed_scope_all_uploads_on
                    Toast.makeText(activity, message, Toast.LENGTH_SHORT).show()
                },
                onAudioOnlyChanged = { audioOnly ->
                    val message =
                        if (audioOnly) R.string.audio_only_default_on
                        else R.string.audio_only_default_off
                    Toast.makeText(activity, message, Toast.LENGTH_SHORT).show()
                },
                onFetchError = { error -> Log.e("ChannelActions", error.toString()) },
            ),
    )
