package com.github.libretube.shared.ui.channel

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.github.libretube.shared.ui.browse.Avatar
import com.github.libretube.shared.ui.browse.ExpandableText
import com.github.libretube.shared.ui.browse.MediaImages
import com.github.libretube.shared.ui.resources.Res
import com.github.libretube.shared.ui.resources.ic_three_dots
import com.github.libretube.shared.ui.resources.ic_verified
import com.github.libretube.shared.ui.resources.subscribers
import com.github.libretube.shared.ui.resources.tooltip_options
import org.jetbrains.compose.resources.painterResource
import org.jetbrains.compose.resources.stringResource

private val WideChannelHeaderWidth = 720.dp

@Composable
internal fun ChannelHeader(
    details: ChannelDetails,
    subscribe: SubscribeController,
    rules: ChannelRules,
    host: ChannelHost,
    images: MediaImages?,
) {
    val channel = details.channel
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val bannerHeight = if (maxWidth >= WideChannelHeaderWidth) 168.dp else 96.dp
        Column(Modifier.fillMaxWidth()) {
            val banner = channel.bannerUrl
            if (images != null && !banner.isNullOrEmpty()) {
                Box(
                    Modifier.fillMaxWidth().height(bannerHeight).clickable {
                        host.showImage(banner)
                    },
                ) {
                    images.Show(banner, Modifier.fillMaxSize())
                }
            }
            Column(
                Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                NameAndAvatar(details, host, images)
                Actions(details, subscribe, rules, host)
                val description = channel.description.orEmpty().trim()
                if (description.isNotEmpty()) {
                    ExpandableText(
                        description,
                        host::copy,
                        host::openLink,
                        style = MaterialTheme.typography.bodyMedium,
                    )
                }
            }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun NameAndAvatar(details: ChannelDetails, host: ChannelHost, images: MediaImages?) {
    val channel = details.channel
    val name = channel.name.orEmpty()
    Row(
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        val avatar = channel.avatarUrl
        if (!avatar.isNullOrEmpty()) {
            Avatar(avatar, name, images, { host.showImage(avatar) }, Modifier.size(56.dp))
        }
        Column(Modifier.weight(1f)) {
            Row(
                horizontalArrangement = Arrangement.spacedBy(4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    name,
                    Modifier.weight(1f, fill = false)
                        .combinedClickable(onLongClick = { host.copy(name) }, onClick = {}),
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    style = MaterialTheme.typography.titleLarge,
                )
                if (channel.verified) {
                    Icon(
                        painterResource(Res.drawable.ic_verified),
                        contentDescription = null,
                        modifier = Modifier.size(16.dp),
                    )
                }
            }
            if (channel.subscriberCount >= 0) {
                Text(
                    stringResource(
                        Res.string.subscribers,
                        host.formatCount(channel.subscriberCount),
                    ),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    style = MaterialTheme.typography.bodyMedium,
                )
            }
        }
    }
}

@Composable
private fun Actions(
    details: ChannelDetails,
    subscribe: SubscribeController,
    rules: ChannelRules,
    host: ChannelHost,
) {
    FlowRow(
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        itemVerticalAlignment = Alignment.CenterVertically,
    ) {
        SubscribeButton(details.info, subscribe)
        NotificationButton(details.id, subscribe, rules)
        MusicRemovalButton(details.id, rules, host::onMusicRemovalChanged)
        IconButton({ host.showChannelOptions(details) }) {
            Icon(
                painterResource(Res.drawable.ic_three_dots),
                stringResource(Res.string.tooltip_options),
            )
        }
    }
}
