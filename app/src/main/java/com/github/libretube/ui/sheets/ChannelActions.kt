package com.github.libretube.ui.sheets

import android.util.Log
import android.widget.Toast
import androidx.fragment.app.FragmentManager
import com.github.libretube.R
import com.github.libretube.api.MediaServiceRepository
import com.github.libretube.constants.IntentData
import com.github.libretube.enums.ShareObjectType
import com.github.libretube.extensions.TAG
import com.github.libretube.extensions.legacyBundleOf
import com.github.libretube.extensions.toID
import com.github.libretube.helpers.BackgroundHelper
import com.github.libretube.helpers.NavigationHelper
import com.github.libretube.obj.ShareData
import com.github.libretube.parcelable.PlayerData
import com.github.libretube.shared.ui.browse.ChannelOption
import com.github.libretube.shared.ui.browse.ChannelOptionsState
import com.github.libretube.ui.base.BaseActivity
import com.github.libretube.ui.dialogs.ShareDialog
import com.github.libretube.util.ChannelSettingSet
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** What the options of a channel do, for the View and the Compose sheet alike. */
class ChannelActions(
    private val activity: BaseActivity,
    private val channelId: String,
    private val channelName: String?,
    private val channelAvatar: String?,
    private val isSubscribed: Boolean,
    private val fragmentManager: FragmentManager = activity.supportFragmentManager,
) {
    fun state() =
        ChannelOptionsState(
            isSubscribed = isSubscribed,
            isSeriesOnly = ChannelSettingSet.seriesOnlyFeedScope.isEnabled(channelId),
            isAudioOnly = ChannelSettingSet.audioOnlyDefault.isEnabled(channelId),
        )

    suspend fun run(option: ChannelOption) {
        when (option) {
            ChannelOption.SHARE -> share()
            ChannelOption.PLAY_LATEST ->
                latestVideo()?.let { NavigationHelper.navigateVideo(activity, it) }
            ChannelOption.PLAY_ON_BACKGROUND ->
                latestVideo()?.let { BackgroundHelper.playOnBackground(activity, it) }
            ChannelOption.ADD_TO_GROUP ->
                AddChannelToGroupSheet()
                    .apply { arguments = legacyBundleOf(IntentData.channelId to channelId) }
                    .show(fragmentManager, null)
            ChannelOption.FEED_SCOPE -> toggleFeedScope()
            ChannelOption.AUDIO_ONLY_DEFAULT -> toggleAudioOnly()
        }
    }

    private fun share() {
        ShareDialog()
            .apply {
                arguments =
                    legacyBundleOf(
                        IntentData.id to channelId,
                        IntentData.shareObjectType to ShareObjectType.CHANNEL,
                        IntentData.shareData to
                            ShareData(title = channelName, previewImageUrl = channelAvatar),
                    )
            }
            .show(fragmentManager, null)
    }

    private suspend fun latestVideo(): PlayerData? {
        val channel = runCatching {
            withContext(Dispatchers.IO) { MediaServiceRepository.instance.getChannel(channelId) }
        }
            .onFailure {
                if (it is CancellationException) throw it
                Log.e(TAG(), it.toString())
            }
            .getOrNull()
        val videoId = channel?.relatedStreams?.firstOrNull()?.url?.toID()
        return videoId?.let { PlayerData(videoId = it, channelId = channelId) }
    }

    private fun toggleFeedScope() {
        val seriesOnly = !state().isSeriesOnly
        ChannelSettingSet.seriesOnlyFeedScope.set(channelId, seriesOnly)
        showMessage(
            if (seriesOnly) R.string.feed_scope_series_only_on
            else R.string.feed_scope_all_uploads_on,
        )
    }

    private fun toggleAudioOnly() {
        val audioOnly = !state().isAudioOnly
        ChannelSettingSet.audioOnlyDefault.set(channelId, audioOnly)
        showMessage(
            if (audioOnly) R.string.audio_only_default_on else R.string.audio_only_default_off,
        )
    }

    private fun showMessage(message: Int) =
        Toast.makeText(activity, message, Toast.LENGTH_SHORT).show()
}
