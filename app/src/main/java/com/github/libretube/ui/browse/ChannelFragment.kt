package com.github.libretube.ui.browse

import android.widget.Toast
import androidx.compose.runtime.Composable
import androidx.lifecycle.lifecycleScope
import androidx.navigation.fragment.navArgs
import com.github.libretube.R
import com.github.libretube.api.MediaServiceRepository
import com.github.libretube.api.obj.ContentItem
import com.github.libretube.constants.PreferenceKeys
import com.github.libretube.db.DatabaseHolder
import com.github.libretube.extensions.formatShort
import com.github.libretube.helpers.ClipboardHelper
import com.github.libretube.helpers.NavigationHelper
import com.github.libretube.helpers.PreferenceHelper
import com.github.libretube.repo.UserDataRepository
import com.github.libretube.shared.ui.browse.BrowseLayout
import com.github.libretube.shared.ui.channel.ChannelController
import com.github.libretube.shared.ui.channel.ChannelDetails
import com.github.libretube.shared.ui.channel.ChannelHost
import com.github.libretube.shared.ui.channel.ChannelQuery
import com.github.libretube.shared.ui.channel.ChannelRules
import com.github.libretube.shared.ui.channel.ChannelScreen
import com.github.libretube.shared.ui.channel.ChannelSource
import com.github.libretube.shared.ui.channel.SubscribeController
import com.github.libretube.shared.ui.pin.ParentPinController
import com.github.libretube.shared.ui.pin.ParentPinDialog
import com.github.libretube.shared.ui.search.SearchRow
import com.github.libretube.ui.sheets.ChannelActions
import com.github.libretube.util.AccessControl
import com.github.libretube.util.ChannelSettingSet
import com.github.libretube.util.TextUtils
import kotlinx.coroutines.launch

class ChannelFragment : ComposeBrowseFragment() {
    private val args by navArgs<ChannelFragmentArgs>()
    private val accessControl = AccessControl.instance
    private val pin by lazy { ParentPinController(accessControl) }
    private val subscribe by lazy {
        SubscribeController(lifecycleScope, accessControl, pin, AppSubscriptionStore)
    }
    private val rules by lazy {
        ChannelRules(lifecycleScope, accessControl, pin, ChannelSettingSet.mutedNotifications) {
            PreferenceHelper.getBoolean(PreferenceKeys.NOTIFICATION_ENABLED, true)
        }
    }

    private val controller by lazy {
        ChannelController(
            lifecycleScope,
            ChannelSource(
                { MediaServiceRepository.instance },
                UserDataRepository.instance,
                accessControl,
                areDownloaded = { DatabaseHolder.Database.downloadDao().areVideosDownloaded(it) },
            ),
            ChannelQuery(
                args.channelId,
                args.channelName?.replace("/c/", "")?.replace("/user/", ""),
            ),
        )
    }

    @Composable
    override fun Screen(layout: BrowseLayout) {
        ChannelScreen(controller, subscribe, rules, host, layout, gridState = gridState)
        ParentPinDialog(pin)
    }

    override fun onShown() {
        controller.onShown()
        subscribe.onShown()
        rules.onShown()
    }

    private val host =
        object : ChannelHost {
            override fun open(row: SearchRow) = openItem(row.item)

            override fun openChannel(item: ContentItem) =
                NavigationHelper.navigateChannel(requireContext(), item.uploaderUrl)

            override fun showOptions(row: SearchRow) {
                viewLifecycleOwner.lifecycleScope.launch {
                    val item = row.item
                    val isSubscribed = subscribe.isSubscribed(row.id) == true
                    val items = itemOptions(item, isSubscribed, controller::onWatchedChanged)
                    showSheet(Sheet(item.title ?: item.name.orEmpty(), items))
                }
            }

            override fun showChannelOptions(details: ChannelDetails) {
                val info = details.info
                val isSubscribed = subscribe.isSubscribed(info.id) == true
                val actions =
                    ChannelActions(
                        browseActivity,
                        info.id,
                        info.name,
                        info.avatarUrl,
                        isSubscribed,
                    )
                showSheet(Sheet(info.name, channelItems(actions)))
            }

            override fun showImage(url: String) =
                NavigationHelper.openImagePreview(requireContext(), url)

            override fun copy(text: String) = ClipboardHelper.save(requireContext(), text = text)

            override fun onMusicRemovalChanged(removesMusic: Boolean) {
                val message =
                    if (removesMusic) R.string.music_removal_channel_on
                    else R.string.music_removal_channel_off
                Toast.makeText(requireContext(), message, Toast.LENGTH_SHORT).show()
            }

            override fun details(item: ContentItem) =
                TextUtils.formatViewsString(requireContext(), item.views, item.uploaded)

            override fun formatCount(count: Long) = count.formatShort()
        }
}
