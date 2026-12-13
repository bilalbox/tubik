package com.github.libretube.desktop

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.AnnotatedString
import com.github.libretube.shared.ui.about.AboutHost
import com.github.libretube.shared.ui.about.AboutScreen
import com.github.libretube.util.AccessControl
import com.github.libretube.util.PinPromptAdapter
import com.github.libretube.util.ProtectedAction

/** Desktop implementation of [AboutHost], delegating link/clipboard actions to [DesktopOutside]. */
internal class DesktopAboutHost(
    private val outside: DesktopOutside,
    private val onBack: () -> Unit,
    override val version: String = DesktopVersion.NAME,
    override val deviceInfo: String = desktopDeviceInfo(),
) : AboutHost {
    override fun license(): AnnotatedString =
        AnnotatedString(
            "GNU General Public License v3.0 or later\nhttps://www.gnu.org/licenses/gpl-3.0.html",
        )

    override fun openLink(url: String) = outside.openLink(url)

    override fun copyLink(url: String) = outside.copy(url)

    override fun copy(text: String) = outside.copy(text)

    override fun share(url: String) = outside.copy(url)

    override fun goBack() = onBack()
}

@Composable
internal fun DesktopAbout(
    outside: DesktopOutside,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val host = remember(outside, onBack) { DesktopAboutHost(outside, onBack) }
    AboutScreen(host, modifier)
}

internal fun externalLinkAuthorizer(
    accessControl: AccessControl,
    prompt: PinPromptAdapter,
    onNotice: (String) -> Unit,
): (() -> Unit) -> Unit = { action ->
    accessControl.authorize(
        action = ProtectedAction.OpenExternalLink,
        prompt = prompt,
        onCancelled = {
            if (!accessControl.policy.isPinSet) {
                onNotice("Blocked while Allowlist is on")
            }
        },
        onAuthorized = action,
    )
}

internal fun desktopDeviceInfo(): String = buildString {
    appendLine("App: Tubik Desktop ${DesktopVersion.NAME}")
    appendLine(
        "OS: ${System.getProperty("os.name")} ${System.getProperty("os.version")} (${System.getProperty("os.arch")})",
    )
    append("JVM: ${System.getProperty("java.vendor")} ${System.getProperty("java.version")}")
}
