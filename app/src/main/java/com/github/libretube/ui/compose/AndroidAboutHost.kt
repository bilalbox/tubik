package com.github.libretube.ui.compose

import android.content.Intent
import android.content.res.Resources
import android.graphics.Typeface
import android.os.Build
import android.text.Spanned
import android.text.style.StyleSpan
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.core.text.HtmlCompat
import androidx.core.text.parseAsHtml
import com.github.libretube.BuildConfig
import com.github.libretube.helpers.ClipboardHelper
import com.github.libretube.helpers.IntentHelper
import com.github.libretube.shared.ui.about.AboutHost
import com.github.libretube.ui.base.BaseActivity

/** Android side of the shared About page. */
internal class AndroidAboutHost(private val activity: BaseActivity) : AboutHost {
    override val version = "${BuildConfig.VERSION_NAME} (${BuildConfig.VERSION_CODE})"

    override val deviceInfo
        get() = describeDevice()

    override fun license(): AnnotatedString =
        activity.assets
            .open("gpl3.html")
            .bufferedReader()
            .use { it.readText() }
            .parseAsHtml(HtmlCompat.FROM_HTML_SEPARATOR_LINE_BREAK_PARAGRAPH)
            .toTextWithoutLinks()

    override fun openLink(url: String) = IntentHelper.openLinkFromHref(activity, url)

    override fun copyLink(url: String) = IntentHelper.copyLink(activity, url)

    override fun copy(text: String) = ClipboardHelper.save(activity, text = text, notify = true)

    override fun share(url: String) {
        val intent =
            Intent(Intent.ACTION_SEND).putExtra(Intent.EXTRA_TEXT, url).setType("text/plain")
        IntentHelper.share(activity, intent)
    }

    private fun describeDevice(): String {
        val metrics = Resources.getSystem().displayMetrics
        return """
            Manufacturer: ${Build.MANUFACTURER}
            Board: ${Build.BOARD}
            Arch: ${Build.SUPPORTED_ABIS.firstOrNull()}
            Android SDK: ${Build.VERSION.SDK_INT}
            OS: Android ${Build.VERSION.RELEASE}
            Display: ${metrics.widthPixels}x${metrics.heightPixels}
            Font scale: ${Resources.getSystem().configuration.fontScale}
        """
            .trimIndent()
    }
}

/** Compose would open links by itself, without the Parent PIN. */
internal fun Spanned.toTextWithoutLinks(): AnnotatedString = buildAnnotatedString {
    append(this@toTextWithoutLinks.toString())
    getSpans(0, length, StyleSpan::class.java)
        .filter { it.style and Typeface.BOLD != 0 }
        .forEach {
            addStyle(SpanStyle(fontWeight = FontWeight.Bold), getSpanStart(it), getSpanEnd(it))
        }
}
