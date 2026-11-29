package com.github.libretube.ui.extensions

import android.widget.TextView
import androidx.core.view.isVisible
import com.github.libretube.R
import com.github.libretube.api.SubscriptionHelper
import com.github.libretube.constants.PreferenceKeys
import com.github.libretube.extensions.toastFromMainDispatcher
import com.github.libretube.helpers.PreferenceHelper
import com.github.libretube.ui.dialogs.ParentPinDialogs
import com.github.libretube.util.AccessControl
import com.github.libretube.util.ProtectedAction
import com.google.android.material.button.MaterialButton
import com.google.android.material.snackbar.Snackbar
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private const val UnsubscribeSnackbarDurationMs = 1000

fun TextView.setupSubscriptionButton(
    channelId: String?,
    channelName: String,
    channelAvatar: String?,
    channelVerified: Boolean,
    notificationBell: MaterialButton? = null,
    isSubscribed: Boolean? = null,
    musicRemovalToggle: MaterialButton? = null,
    onIsSubscribedChange: (Boolean) -> Unit = {},
) {
    if (channelId == null) return

    val accessControl = AccessControl.instance
    if (!accessControl.policy.canModifySubscriptions) {
        this@setupSubscriptionButton.isVisible = false
        notificationBell?.isVisible = false
        return
    }

    val notificationsEnabled =
        PreferenceHelper.getBoolean(PreferenceKeys.NOTIFICATION_ENABLED, true)
    var subscribed = false

    fun updateUIStateAndNotifyObservers() {
        onIsSubscribedChange(subscribed)

        this@setupSubscriptionButton.text =
            if (subscribed) context.getString(R.string.unsubscribe)
            else context.getString(R.string.subscribe)

        notificationBell?.isVisible = subscribed && notificationsEnabled
        this@setupSubscriptionButton.isVisible = true
    }

    CoroutineScope(Dispatchers.IO).launch {
        subscribed = isSubscribed ?: SubscriptionHelper.isSubscribed(channelId) ?: false

        withContext(Dispatchers.Main) {
            updateUIStateAndNotifyObservers()
        }
    }

    notificationBell?.setupNotificationBell(channelId)

    val setSubscriptionState: (Boolean) -> Unit = { subscribe ->
        CoroutineScope(Dispatchers.IO).launch {
            try {
                if (subscribe)
                    SubscriptionHelper.subscribe(
                        channelId,
                        channelName,
                        channelAvatar,
                        channelVerified,
                    )
                else {
                    SubscriptionHelper.unsubscribe(channelId)
                    // Unsubscribing drops the Channel Opt-Out; skip rows since rebound.
                    withContext(Dispatchers.Main) {
                        musicRemovalToggle
                            ?.takeIf { it.tag == channelId }
                            ?.setupMusicRemovalToggle(channelId)
                    }
                }
            } catch (e: Exception) {
                context.toastFromMainDispatcher(e.message.orEmpty())
                return@launch
            }
        }
        subscribed = subscribe

        updateUIStateAndNotifyObservers()
    }

    setOnClickListener {
        if (!accessControl.policy.canModifySubscriptions) {
            this@setupSubscriptionButton.isVisible = false
            notificationBell?.isVisible = false
            return@setOnClickListener
        }
        val subscribe = !subscribed
        accessControl.authorize(
            ProtectedAction.ChangeSubscription(subscribe),
            ParentPinDialogs.promptAdapter(context),
        ) {
            CoroutineScope(Dispatchers.Main).launch {
                if (!subscribe) {
                    Snackbar.make(
                            context,
                            rootView,
                            context.getString(R.string.unsubscribe_snackbar_message, channelName),
                            UnsubscribeSnackbarDurationMs,
                        )
                        .setAction(
                            R.string.undo,
                            {
                                setSubscriptionState(true)
                            },
                        )
                        .show()
                }
                setSubscriptionState(subscribe)
            }
        }
    }
}
