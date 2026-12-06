package com.github.libretube.ui.activities

import android.content.Intent
import android.content.res.Resources
import android.graphics.Typeface
import android.os.Build
import android.os.Bundle
import android.text.Spanned
import android.text.style.StyleSpan
import androidx.compose.ui.platform.ComposeView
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
import com.github.libretube.shared.ui.about.AboutScreen
import com.github.libretube.ui.base.BaseActivity
import com.github.libretube.ui.compose.AppTheme

class AboutActivity : BaseActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val view = ComposeView(this)
        setContentView(view)
        view.setContent { AppTheme(this) { AboutScreen(host) } }
    }

    internal val host =
        object : AboutHost {
            override val version = "${BuildConfig.VERSION_NAME} (${BuildConfig.VERSION_CODE})"

            override val deviceInfo
                get() = this@AboutActivity.deviceInfo()

            override fun license(): AnnotatedString =
                assets
                    .open("gpl3.html")
                    .bufferedReader()
                    .use { it.readText() }
                    .parseAsHtml(HtmlCompat.FROM_HTML_SEPARATOR_LINE_BREAK_PARAGRAPH)
                    .toTextWithoutLinks()

            override fun openLink(url: String) =
                IntentHelper.openLinkFromHref(this@AboutActivity, url)

            override fun copyLink(url: String) = IntentHelper.copyLink(this@AboutActivity, url)

            override fun copy(text: String) =
                ClipboardHelper.save(this@AboutActivity, text = text, notify = true)

            override fun share(url: String) {
                val intent =
                    Intent(Intent.ACTION_SEND)
                        .putExtra(Intent.EXTRA_TEXT, url)
                        .setType("text/plain")
                IntentHelper.share(this@AboutActivity, intent)
            }

            override fun goBack() = onBackPressedDispatcher.onBackPressed()
        }

    private fun deviceInfo(): String {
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
