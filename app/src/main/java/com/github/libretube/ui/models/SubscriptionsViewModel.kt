package com.github.libretube.ui.models

import android.content.Context
import android.util.Log
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.github.libretube.R
import com.github.libretube.extensions.TAG
import com.github.libretube.extensions.toastFromMainThread
import com.github.libretube.helpers.PreferenceHelper
import com.github.libretube.shared.ui.app.FeedSession
import kotlinx.coroutines.Dispatchers

/** Keeps the shared [FeedSession] while the activity is recreated. */
class SubscriptionsViewModel : ViewModel() {
    val session = FeedSession(viewModelScope, Dispatchers.IO) { PreferenceHelper.settingsStore }

    companion object {
        /** Tells the user about a failed request, as long as the app is around. */
        fun serverError(context: Context): (Throwable) -> Unit {
            val app = context.applicationContext
            return {
                Log.e(TAG(), it.toString())
                app.toastFromMainThread(R.string.server_error)
            }
        }
    }
}
