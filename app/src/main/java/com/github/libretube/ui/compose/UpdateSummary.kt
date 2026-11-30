package com.github.libretube.ui.compose

import android.content.Context
import android.text.format.DateUtils
import com.github.libretube.BuildConfig
import com.github.libretube.R
import com.github.libretube.updater.AppUpdater
import com.github.libretube.updater.UpdateCheckResult

internal fun updateSummary(context: Context): String {
    val cached = AppUpdater.getInstance(context).cachedState()
    return when (val result = cached.result) {
        is UpdateCheckResult.UpdateAvailable ->
            context.getString(
                R.string.update_summary_available,
                result.manifest.versionName,
                BuildConfig.VERSION_NAME,
            )
        is UpdateCheckResult.IncompatibleSdk ->
            context.getString(
                R.string.update_summary_incompatible,
                BuildConfig.VERSION_NAME,
                result.manifest.versionName,
                result.manifest.minSdk,
            )
        is UpdateCheckResult.UpToDate -> {
            if (cached.lastCheckTimestampMillis > 0L) {
                val relative =
                    DateUtils.getRelativeTimeSpanString(
                        cached.lastCheckTimestampMillis,
                        System.currentTimeMillis(),
                        DateUtils.MINUTE_IN_MILLIS,
                    )
                context.getString(
                    R.string.update_summary_up_to_date_checked,
                    BuildConfig.VERSION_NAME,
                    relative,
                )
            } else {
                context.getString(R.string.update_summary_up_to_date, BuildConfig.VERSION_NAME)
            }
        }
        else -> context.getString(R.string.update_summary_unchecked, BuildConfig.VERSION_NAME)
    }
}
