package com.github.libretube.shared.ui.video

import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.ElevatedButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.github.libretube.extensions.toID
import com.github.libretube.shared.ui.browse.Avatar
import com.github.libretube.shared.ui.channel.ChannelInfo
import com.github.libretube.shared.ui.channel.SubscribeButton
import com.github.libretube.shared.ui.channel.UndoUnsubscribe
import com.github.libretube.shared.ui.resources.Res
import com.github.libretube.shared.ui.resources.audio
import com.github.libretube.shared.ui.resources.comments
import com.github.libretube.shared.ui.resources.download
import com.github.libretube.shared.ui.resources.ic_arrow_up_down
import com.github.libretube.shared.ui.resources.ic_copy
import com.github.libretube.shared.ui.resources.ic_download
import com.github.libretube.shared.ui.resources.ic_headphones
import com.github.libretube.shared.ui.resources.ic_open
import com.github.libretube.shared.ui.resources.ic_save
import com.github.libretube.shared.ui.resources.ic_share
import com.github.libretube.shared.ui.resources.ic_video
import com.github.libretube.shared.ui.resources.pip
import com.github.libretube.shared.ui.resources.save
import com.github.libretube.shared.ui.resources.screenshot
import com.github.libretube.shared.ui.resources.share
import com.github.libretube.shared.ui.resources.subscribers
import com.github.libretube.shared.ui.resources.video
import org.jetbrains.compose.resources.DrawableResource
import org.jetbrains.compose.resources.StringResource
import org.jetbrains.compose.resources.painterResource
import org.jetbrains.compose.resources.stringResource

/**
 * What is below the video. It doesn't scroll by itself.
 *
 * @param showsRelated whether related videos are below that, instead of next to the video
 */
@Composable
fun VideoPage(host: VideoPageHost, showsRelated: Boolean, modifier: Modifier = Modifier) {
    val state = host.controller.state
    Surface(modifier.fillMaxWidth(), color = MaterialTheme.colorScheme.background) {
        val video = state.video
        if (video == null) {
            Column(Modifier.fillMaxWidth()) {}
        } else {
            val snackbar = remember { SnackbarHostState() }
            UndoUnsubscribe(host.subscribe, snackbar)
            Box(Modifier.fillMaxWidth()) {
                Column(Modifier.fillMaxWidth()) {
                    Description(video, state.label, host.video)
                    Buttons(video, host.buttons)
                    ChannelRow(video, host)
                    if (state.canComment) CommentsButton(host.video::openComments)
                    if (showsRelated) RelatedRow(host)
                }
                SnackbarHost(snackbar, Modifier.align(Alignment.BottomCenter))
            }
        }
    }
}

@Composable
private fun Buttons(video: VideoDetails, buttons: VideoButtons) {
    Row(
        Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = 12.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        IconTextButton(Res.drawable.ic_share, Res.string.share, buttons.share)
        if (!video.streams.isLive && !video.isOffline) {
            IconTextButton(Res.drawable.ic_download, Res.string.download, buttons.download)
        }
        IconTextButton(Res.drawable.ic_save, Res.string.save, buttons.save)
        if (buttons.isAudioOnly()) {
            IconTextButton(Res.drawable.ic_video, Res.string.video, buttons.playVideo)
        } else {
            IconTextButton(Res.drawable.ic_headphones, Res.string.audio, buttons.playAudio)
        }
        buttons.enterPip?.let { IconTextButton(Res.drawable.ic_open, Res.string.pip, it) }
        IconTextButton(Res.drawable.ic_copy, Res.string.screenshot, buttons.takeScreenshot)
    }
}

@Composable
private fun IconTextButton(icon: DrawableResource, text: StringResource, onClick: () -> Unit) {
    ElevatedButton(onClick) {
        Icon(painterResource(icon), contentDescription = null, modifier = Modifier.size(18.dp))
        Text(stringResource(text), Modifier.padding(start = 8.dp), maxLines = 1)
    }
}

@Composable
private fun ChannelRow(video: VideoDetails, host: VideoPageHost) {
    val streams = video.streams
    Row(
        Modifier.fillMaxWidth()
            .clickable { host.video.openChannel(streams.uploaderUrl) }
            .padding(horizontal = 12.dp, vertical = 10.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        streams.uploaderAvatar?.let {
            Avatar(
                it,
                streams.uploader,
                host.images,
                { host.video.openChannel(streams.uploaderUrl) },
            )
        }
        Column(Modifier.weight(1f)) {
            Text(
                streams.uploader,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                style = MaterialTheme.typography.titleSmall,
            )
            if (streams.uploaderSubscriberCount >= 0) {
                val count = host.video.format.formatCount(streams.uploaderSubscriberCount)
                Text(
                    stringResource(Res.string.subscribers, count),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    style = MaterialTheme.typography.bodySmall,
                )
            }
        }
        streams.uploaderUrl?.toID()?.let {
            val info =
                ChannelInfo(it, streams.uploader, streams.uploaderAvatar, streams.uploaderVerified)
            SubscribeButton(info, host.subscribe)
        }
    }
}

@Composable
private fun CommentsButton(onClick: () -> Unit) {
    ElevatedButton(onClick, Modifier.fillMaxWidth().padding(horizontal = 12.dp)) {
        Text(stringResource(Res.string.comments), Modifier.weight(1f))
        Icon(
            painterResource(Res.drawable.ic_arrow_up_down),
            contentDescription = null,
            modifier = Modifier.size(14.dp),
        )
    }
}
