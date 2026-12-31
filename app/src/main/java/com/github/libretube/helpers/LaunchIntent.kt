package com.github.libretube.helpers

import android.content.Intent
import com.github.libretube.constants.IntentData
import com.github.libretube.shared.ui.navigation.LaunchExtras

/** What [Intent]s of other apps, notifications and shortcuts are allowed to ask for. */
fun Intent.toLaunchExtras() =
    LaunchExtras(
        maximizesPlayer = getBooleanExtra(IntentData.maximizePlayer, false),
        isAudioOnly = getBooleanExtra(IntentData.audioOnly, false),
        isOffline = getBooleanExtra(IntentData.offlinePlayer, false),
        channelId = getStringExtra(IntentData.channelId),
        channelName = getStringExtra(IntentData.channelName),
        playlistId = getStringExtra(IntentData.playlistId),
        videoIds = getStringArrayExtra(IntentData.videoIds)?.toList(),
        videoId = getStringExtra(IntentData.videoId),
        seconds = getLongExtra(IntentData.timeStamp, 0L),
        query = getStringExtra(IntentData.query),
        opensDownloads = getBooleanExtra(IntentData.OPEN_DOWNLOADS, false),
        opensUpdate = getBooleanExtra(IntentData.OPEN_UPDATE, false),
        shortcut = getStringExtra(IntentData.fragmentToOpen),
    )
