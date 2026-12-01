package com.github.libretube.ui.browse

import androidx.compose.runtime.Composable
import com.github.libretube.api.MediaServiceRepository
import com.github.libretube.api.obj.ContentItem
import com.github.libretube.constants.PreferenceKeys
import com.github.libretube.db.DatabaseHolder
import com.github.libretube.extensions.formatShort
import com.github.libretube.helpers.ClipboardHelper
import com.github.libretube.helpers.LinkOpener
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
import com.github.libretube.ui.activities.AbstractPlayerHostActivity
import com.github.libretube.ui.sheets.ChannelActions
import com.github.libretube.util.AccessControl
import com.github.libretube.util.ChannelSettingSet
import com.github.libretube.util.TextUtils
import kotlinx.coroutines.launch

class ChannelPage(
    activity: AbstractPlayerHostActivity,
    id: String? = null,
    name: String? = null,
) : BrowsePage(activity) {
    private val accessControl = AccessControl.instance
    private val pin by lazy { ParentPinController(accessControl) }
    private val subscribe by lazy {
        SubscribeController(scope, accessControl, pin, AppSubscriptionStore)
    }
    private val rules by lazy {
        ChannelRules(scope, accessControl, pin, ChannelSettingSet.mutedNotifications) {
            PreferenceHelper.getBoolean(PreferenceKeys.NOTIFICATION_ENABLED, true)
        }
    }

    private val controller by lazy {
        ChannelController(
            scope,
            ChannelSource(
                { MediaServiceRepository.instance },
                UserDataRepository.instance,
                accessControl,
                areDownloaded = { DatabaseHolder.Database.downloadDao().areVideosDownloaded(it) },
            ),
            ChannelQuery(
                id,
                name?.replace("/c/", "")?.replace("/user/", ""),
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
                NavigationHelper.navigateChannel(activity, item.uploaderUrl)

            override fun showOptions(row: SearchRow) {
                shownScope.launch {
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
                        activity,
                        info.id,
                        info.name,
                        info.avatarUrl,
                        isSubscribed,
                    ) {
                        showAddToGroup(info.id)
                    }
                showSheet(Sheet(info.name, channelItems(actions)))
            }

            override fun showImage(url: String) = NavigationHelper.openImagePreview(activity, url)

            override fun copy(text: String) = ClipboardHelper.save(activity, text = text)

            override fun openLink(url: String) = LinkOpener.open(activity, url)

            override fun onMusicRemovalChanged(removesMusic: Boolean) =
                showMusicRemovalChanged(removesMusic)

            override fun details(item: ContentItem) =
                TextUtils.formatViewsString(activity, item.views, item.uploaded)

            override fun formatCount(count: Long) = count.formatShort()
        }
}
