package com.github.libretube.shared.ui.about

import androidx.compose.ui.text.AnnotatedString

/** For previews. */
internal object NoAbout : AboutHost {
    override val version = "1.3.2 (132)"
    override val deviceInfo = ""

    override fun license() = AnnotatedString("")

    override fun openLink(url: String) = Unit

    override fun copyLink(url: String) = Unit

    override fun copy(text: String) = Unit

    override fun share(url: String) = Unit
}
