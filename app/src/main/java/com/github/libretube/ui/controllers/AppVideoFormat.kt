package com.github.libretube.ui.controllers

import android.content.Context
import com.github.libretube.api.obj.StreamItem
import com.github.libretube.extensions.formatShort
import com.github.libretube.shared.ui.video.VideoFormat
import com.github.libretube.util.TextUtils
import kotlin.time.Instant

class AppVideoFormat(private val context: Context) : VideoFormat {
    override fun formatCount(count: Long) = count.formatShort()

    override fun formatFullCount(count: Long) = "%,d".format(count)

    override fun formatAge(millis: Long) = TextUtils.formatRelativeDate(millis).toString()

    override fun formatDate(millis: Long) =
        TextUtils.localizeInstant(Instant.fromEpochMilliseconds(millis))

    override fun details(item: StreamItem) =
        TextUtils.formatViewsString(context, item.views ?: -1, item.uploaded, item.uploaderName)
}
