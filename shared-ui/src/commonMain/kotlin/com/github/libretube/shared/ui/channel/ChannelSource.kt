package com.github.libretube.shared.ui.channel

import com.github.libretube.api.MediaServiceRepository
import com.github.libretube.api.obj.Channel
import com.github.libretube.api.obj.ChannelTab
import com.github.libretube.api.obj.ContentItem
import com.github.libretube.api.obj.StreamItem
import com.github.libretube.repo.UserDataRepository
import com.github.libretube.shared.ui.browse.online
import com.github.libretube.shared.ui.search.SearchRow
import com.github.libretube.shared.ui.search.contentRows
import com.github.libretube.util.AccessControl
import com.github.libretube.util.normalizeChannelId

/** What the channel is looked up by. Only [id] or neither may be known. */
data class ChannelQuery(val id: String?, val name: String?)

data class ChannelPage(val items: List<ContentItem>, val next: String?)

/** A channel and its content, of which only what the Allowlist lets the user see gets through. */
class ChannelSource(
    private val media: () -> MediaServiceRepository,
    private val userData: UserDataRepository,
    private val accessControl: AccessControl,
    private val areDownloaded: suspend (List<String>) -> List<Boolean>,
) {
    val isAllowlistOn: Boolean
        get() = accessControl.policy.allowlistEnabled

    /** Fails with ChannelNotAllowedException if the Allowlist hides the channel. */
    suspend fun channel(query: ChannelQuery): Channel = online {
        val id = query.id
        if (id != null) media().getChannel(id)
        else media().getChannelByName(checkNotNull(query.name))
    }

    suspend fun isAllowed(channelId: String): Boolean =
        accessControl.snapshot().isChannelAllowed(channelId)

    suspend fun page(channelId: String, tab: ChannelTab, next: String?): ChannelPage = online {
        if (tab.data.isNotEmpty()) {
            val page = media().getChannelTab(tab.data, next)
            ChannelPage(page.content.ownedBy(channelId), page.nextpage)
        } else {
            val page = media().getChannelNextPage(channelId, checkNotNull(next))
            videos(channelId, page)
        }
    }

    /** The videos that came with the channel itself. */
    fun videos(channelId: String, channel: Channel): ChannelPage =
        ChannelPage(
            channel.relatedStreams.map { it.toContentItem() }.ownedBy(channelId),
            channel.nextpage,
        )

    /**
     * Content without an uploader is the channel's own. Naming the owner lets the Allowlist and the
     * channel's audio-only default recognize it.
     */
    private fun List<ContentItem>.ownedBy(channelId: String) = map {
        val isOwn = it.uploaderUrl == null && it.type != StreamItem.TYPE_CHANNEL
        if (isOwn) it.copy(uploaderUrl = channelId) else it
    }

    suspend fun allowed(items: List<ContentItem>): List<ContentItem> {
        val snapshot = accessControl.snapshot()
        return items.filter(snapshot::isContentItemAllowed)
    }

    suspend fun rows(items: List<ContentItem>): List<SearchRow> =
        contentRows(allowed(items), userData, areDownloaded)
}

internal fun ContentItem.isFrom(channelId: String) = normalizeChannelId(uploaderUrl) == channelId

private fun StreamItem.toContentItem() =
    ContentItem(
        url = url.orEmpty(),
        type = StreamItem.TYPE_STREAM,
        thumbnail = thumbnail.orEmpty(),
        title = title,
        uploaderUrl = uploaderUrl,
        uploaderAvatar = uploaderAvatar,
        duration = duration ?: -1,
        views = views ?: -1,
        isShort = isShort,
        uploaderVerified = uploaderVerified,
        uploaderName = uploaderName,
        uploaded = uploaded,
        shortDescription = shortDescription,
    )
