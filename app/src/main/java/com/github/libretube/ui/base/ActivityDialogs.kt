package com.github.libretube.ui.base

import android.content.Intent
import android.os.Bundle
import android.view.ViewGroup
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.ComposeView
import androidx.core.app.ActivityCompat
import androidx.core.graphics.drawable.toBitmap
import androidx.core.net.toUri
import androidx.lifecycle.DefaultLifecycleObserver
import androidx.lifecycle.LifecycleOwner
import com.github.libretube.helpers.ClipboardHelper
import com.github.libretube.helpers.IntentHelper
import com.github.libretube.helpers.NavBarHelper
import com.github.libretube.helpers.NavigationHelper
import com.github.libretube.helpers.PreferenceHelper
import com.github.libretube.shared.ui.dialogs.ErrorLogDialog
import com.github.libretube.shared.ui.dialogs.LinkApp
import com.github.libretube.shared.ui.dialogs.LinkChooser
import com.github.libretube.shared.ui.dialogs.RestartDialog
import com.github.libretube.shared.ui.dialogs.TabsDialog
import com.github.libretube.shared.ui.navigation.TabSettings
import com.github.libretube.shared.ui.pin.ParentPinController
import com.github.libretube.shared.ui.pin.ParentPinDialog
import com.github.libretube.shared.ui.playlist.PlaylistDialogContent
import com.github.libretube.ui.compose.AppTheme

/**
 * Shows the dialogs of [activity], and the Parent PIN above them.
 *
 * @param showsPin whether nothing else in the activity shows [pin]
 */
internal class ActivityDialogs(
    private val activity: BaseActivity,
    val pin: ParentPinController,
    private val showsPin: Boolean,
) {
    private var view: ComposeView? = null
    val playlists by lazy { PlaylistDialogs(activity, this) }

    /** Called when the last dialog is closed. */
    var onClosed: () -> Unit = {}
    private var shown by mutableStateOf<ActivityDialog?>(null)

    val current: ActivityDialog?
        get() = shown

    init {
        activity.lifecycle.addObserver(
            object : DefaultLifecycleObserver {
                // what the PIN is asked for belongs to this activity, and is over without it
                override fun onDestroy(owner: LifecycleOwner) = pin.dismiss()
            },
        )
    }

    fun show(dialog: ActivityDialog) {
        shown = dialog
        addView()
    }

    /** What went wrong before is told once. */
    fun showErrorLog() {
        show(ActivityDialog.ErrorLog(PreferenceHelper.getErrorLog()))
        PreferenceHelper.saveErrorLog("")
    }

    fun dismiss() {
        shown = null
        onClosed()
    }

    fun requestPin(onVerified: () -> Unit, onCancelled: () -> Unit) {
        pin.requestPinVerification(onVerified, onCancelled)
        addView()
    }

    private fun addView() {
        if (view != null) return
        // dialogs have windows of their own, this only has to be somewhere in the activity, which
        // may have no content
        val added = ComposeView(activity)
        activity.addContentView(added, ViewGroup.LayoutParams(0, 0))
        added.setContent { AppTheme(activity) { Content() } }
        view = added
    }

    @Composable
    private fun Content() {
        when (val dialog = shown) {
            ActivityDialog.Restart ->
                RestartDialog(
                    {
                        ActivityCompat.recreate(activity)
                        NavigationHelper.restartMainActivity(activity)
                    },
                    ::dismiss,
                )
            ActivityDialog.Tabs -> TabsDialog(remember { NavBarHelper.tabs() }, ::save, ::dismiss)
            is ActivityDialog.ErrorLog ->
                ErrorLogDialog(
                    dialog.text,
                    { ClipboardHelper.save(activity, text = dialog.text, notify = true) },
                    ::dismiss,
                )
            is ActivityDialog.LinkChooser -> Chooser(dialog.link)
            is ActivityDialog.Playlist ->
                PlaylistDialogContent(dialog.dialog, playlists.editor, playlists)
            null -> Unit
            else -> MediaDialog(dialog, activity, ::dismiss)
        }
        // last, so that it is above the others
        if (showsPin) ParentPinDialog(pin)
    }

    private fun save(tabs: TabSettings) {
        NavBarHelper.save(tabs)
        show(ActivityDialog.Restart)
    }

    @Composable
    private fun Chooser(link: String) {
        val manager = activity.packageManager
        val apps =
            remember(link) {
                IntentHelper.getResolveInfo(activity, link).map {
                    LinkApp(
                        it.activityInfo.packageName,
                        it.loadLabel(manager).toString(),
                        it.loadIcon(manager)?.toBitmap()?.asImageBitmap(),
                    )
                }
            }
        LinkChooser(apps, { openWith(it, link) }, ::dismiss)
    }

    internal fun openWith(app: LinkApp, link: String) {
        dismiss()
        val _ = runCatching {
            activity.startActivity(Intent(Intent.ACTION_VIEW, link.toUri()).setPackage(app.id))
        }
    }

    /** Neither the PIN nor what it allowed is kept. */
    fun save(state: Bundle) = current?.save(state)

    /** Call when the content of the activity is there. */
    fun restore(state: Bundle) = restoreActivityDialog(state)?.let(::show)
}
