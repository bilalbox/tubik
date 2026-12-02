package com.github.libretube.helpers

import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ResolveInfo
import android.net.Uri
import android.os.Build
import androidx.core.net.toUri
import com.github.libretube.R
import com.github.libretube.constants.IntentData
import com.github.libretube.extensions.isChannelHandle
import com.github.libretube.extensions.toastFromMainThread
import com.github.libretube.ui.base.ActivityDialog
import com.github.libretube.ui.base.BaseActivity
import com.github.libretube.util.AccessControl
import com.github.libretube.util.PinPromptAdapter
import com.github.libretube.util.ProtectedAction
import com.github.libretube.util.TextUtils.toTimeInSeconds
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.launch

object IntentHelper {
    private fun getResolveIntent(link: String) =
        Intent(Intent.ACTION_VIEW).setData(link.toUri()).setFlags(Intent.FLAG_ACTIVITY_NEW_TASK)

    fun getResolveInfo(context: Context, link: String): List<ResolveInfo> {
        val intent = getResolveIntent(link)

        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            context.packageManager.queryIntentActivities(
                intent,
                PackageManager.ResolveInfoFlags.of(PackageManager.MATCH_ALL.toLong()),
            )
        } else {
            context.packageManager.queryIntentActivities(intent, PackageManager.MATCH_ALL)
        }
    }

    fun openLinkFromHref(
        context: Context,
        link: String,
        forceDefaultOpen: Boolean = false,
        accessControl: AccessControl = AccessControl.instance,
        prompt: PinPromptAdapter = promptOf(context),
    ) {
        leaveApp(context, accessControl, prompt) {
            openAuthorizedLink(context, link, forceDefaultOpen)
        }
    }

    /** Hands something to other apps, which needs the Parent PIN while the Allowlist is on. */
    fun share(
        context: Context,
        intent: Intent,
        title: CharSequence? = null,
        accessControl: AccessControl = AccessControl.instance,
        prompt: PinPromptAdapter = promptOf(context),
        prepare: suspend (Intent) -> Unit = {},
    ) =
        leaveApp(context, accessControl, prompt) {
            MainScope().launch {
                prepare(intent)
                context.startActivity(Intent.createChooser(intent, title))
            }
        }

    /** Copies a link, which could be opened anywhere, so this is like sharing it. */
    fun copyLink(
        context: Context,
        link: String,
        accessControl: AccessControl = AccessControl.instance,
        prompt: PinPromptAdapter = promptOf(context),
    ) = leaveApp(context, accessControl, prompt) { ClipboardHelper.save(context, text = link) }

    private fun leaveApp(
        context: Context,
        accessControl: AccessControl,
        prompt: PinPromptAdapter,
        leave: () -> Unit,
    ) =
        accessControl.authorize(
            ProtectedAction.OpenExternalLink,
            prompt,
            onCancelled = { if (!accessControl.policy.isPinSet) LinkOpener.tellBlocked(context) },
            onAuthorized = leave,
        )

    private fun openAuthorizedLink(
        context: Context,
        link: String,
        forceDefaultOpen: Boolean,
    ) {
        val resolveInfoList = getResolveInfo(context, link)

        val dialogs = ContextHelper.tryUnwrapActivity<BaseActivity>(context)?.dialogs
        if (resolveInfoList.isEmpty() || forceDefaultOpen || dialogs == null) {
            try {
                context.startActivity(getResolveIntent(link))
            } catch (e: Exception) {
                context.toastFromMainThread(R.string.error)
            }
        } else {
            dialogs.show(ActivityDialog.LinkChooser(link))
        }
    }

    /** Where there is no activity that could ask, nothing is allowed. */
    private fun promptOf(context: Context) = PinPromptAdapter { onVerified, onCancelled ->
        val activity = ContextHelper.tryUnwrapActivity<BaseActivity>(context)
        val canAsk = activity != null && !activity.isFinishing && !activity.isDestroyed
        if (canAsk) activity.dialogs.requestPin(onVerified, onCancelled) else onCancelled()
    }

    fun resolveType(uri: Uri) = resolveType(Intent(), uri)

    /** Resolve the uri and return a bundle with the arguments */
    fun resolveType(intent: Intent, uri: Uri) =
        with(intent) {
            val lastSegment = uri.lastPathSegment
            val secondLastSegment = uri.pathSegments.getOrNull(uri.pathSegments.size - 2)
            val firstSegment = uri.pathSegments.firstOrNull()
            when {
                // also for a part of the channel, such as /@name/videos
                firstSegment?.isChannelHandle() == true -> {
                    putExtra(IntentData.channelName, firstSegment)
                }
                lastSegment == "results" -> {
                    putExtra(IntentData.query, uri.getQueryParameter("search_query"))
                }
                secondLastSegment == "channel" -> {
                    putExtra(IntentData.channelId, lastSegment)
                }
                secondLastSegment == "c" || secondLastSegment == "user" -> {
                    putExtra(IntentData.channelName, lastSegment)
                }
                lastSegment == "playlist" -> {
                    putExtra(IntentData.playlistId, uri.getQueryParameter("list"))
                }
                lastSegment == "watch_videos" -> {
                    putExtra(IntentData.playlistName, uri.getQueryParameter("title"))
                    val videoIds = uri.getQueryParameter("video_ids")?.split(",")
                    putExtra(IntentData.videoIds, videoIds?.toTypedArray())
                }
                else -> {
                    val id = if (lastSegment == "watch") uri.getQueryParameter("v") else lastSegment
                    putExtra(IntentData.videoId, id)
                    putExtra(IntentData.timeStamp, uri.getQueryParameter("t")?.toTimeInSeconds())
                }
            }
        }
}
