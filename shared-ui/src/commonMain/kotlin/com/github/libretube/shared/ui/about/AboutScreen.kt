package com.github.libretube.shared.ui.about

import androidx.compose.foundation.Image
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Card
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.unit.dp
import com.github.libretube.shared.ui.dialogs.TextDialog
import com.github.libretube.shared.ui.resources.Res
import com.github.libretube.shared.ui.resources.about
import com.github.libretube.shared.ui.resources.app_name
import com.github.libretube.shared.ui.resources.copied_to_clipboard
import com.github.libretube.shared.ui.resources.device_info
import com.github.libretube.shared.ui.resources.github
import com.github.libretube.shared.ui.resources.ic_arrow_back
import com.github.libretube.shared.ui.resources.ic_device
import com.github.libretube.shared.ui.resources.ic_github
import com.github.libretube.shared.ui.resources.ic_license
import com.github.libretube.shared.ui.resources.ic_privacy
import com.github.libretube.shared.ui.resources.ic_region
import com.github.libretube.shared.ui.resources.ic_tubik_logo
import com.github.libretube.shared.ui.resources.license
import com.github.libretube.shared.ui.resources.navigate_back
import com.github.libretube.shared.ui.resources.open_copied
import com.github.libretube.shared.ui.resources.privacy_policy
import com.github.libretube.shared.ui.resources.website
import com.github.libretube.shared.ui.theme.MaxContentWidth
import kotlinx.coroutines.launch
import org.jetbrains.compose.resources.DrawableResource
import org.jetbrains.compose.resources.StringResource
import org.jetbrains.compose.resources.painterResource
import org.jetbrains.compose.resources.stringResource

/** The links in the About screen. They lead out of the app, so the host checks that. */
object AboutLinks {
    const val WEBSITE = "https://tubik.23p.dev"
    const val GITHUB = "https://github.com/bilalbox/tubik"
    const val PRIVACY_POLICY = "https://tubik.23p.dev/privacy"
    const val LICENSE = "https://gnu.org/"
}

interface AboutHost {
    val version: String

    val deviceInfo: String

    /** Without any links, as those would lead out of the app unchecked. */
    fun license(): AnnotatedString

    fun openLink(url: String)

    fun copyLink(url: String)

    fun copy(text: String)

    fun share(url: String)

    fun goBack()
}

private enum class AboutDialog {
    LICENSE,
    DEVICE,
}

private enum class AboutCard(
    val title: StringResource,
    val icon: DrawableResource,
    val link: String?,
    val dialog: AboutDialog? = null,
) {
    WEBSITE(Res.string.website, Res.drawable.ic_region, AboutLinks.WEBSITE),
    GITHUB(Res.string.github, Res.drawable.ic_github, AboutLinks.GITHUB),
    PRIVACY(Res.string.privacy_policy, Res.drawable.ic_privacy, AboutLinks.PRIVACY_POLICY),
    LICENSE(
        Res.string.license,
        Res.drawable.ic_license,
        AboutLinks.LICENSE,
        AboutDialog.LICENSE,
    ),
    DEVICE(Res.string.device_info, Res.drawable.ic_device, null, AboutDialog.DEVICE),
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AboutScreen(host: AboutHost, modifier: Modifier = Modifier) {
    var dialog by rememberSaveable { mutableStateOf<AboutDialog?>(null) }
    val snackbar = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()
    val copied = stringResource(Res.string.copied_to_clipboard)
    val open = stringResource(Res.string.open_copied)
    Scaffold(
        modifier,
        topBar = {
            TopAppBar(
                { Text(stringResource(Res.string.about)) },
                navigationIcon = {
                    IconButton(host::goBack) {
                        Icon(
                            painterResource(Res.drawable.ic_arrow_back),
                            stringResource(Res.string.navigate_back),
                        )
                    }
                },
                colors =
                    TopAppBarDefaults.topAppBarColors(
                        containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
                    ),
            )
        },
        snackbarHost = { SnackbarHost(snackbar) },
    ) { padding ->
        Box(Modifier.fillMaxSize().padding(padding), contentAlignment = Alignment.TopCenter) {
            Column(
                Modifier.widthIn(max = MaxContentWidth)
                    .verticalScroll(rememberScrollState())
                    .padding(16.dp),
                Arrangement.spacedBy(8.dp),
            ) {
                Header(host)
                AboutCard.entries.forEach { card ->
                    val click: () -> Unit = {
                        if (card.dialog != null) dialog = card.dialog
                        else card.link?.let(host::openLink)
                    }
                    val copy: ((String) -> Unit) = { link ->
                        host.copyLink(link)
                        scope.launch {
                            val result =
                                snackbar.showSnackbar(
                                    copied,
                                    open,
                                    duration = SnackbarDuration.Long,
                                )
                            if (result == SnackbarResult.ActionPerformed) host.openLink(link)
                        }
                    }
                    LinkCard(card, click, card.link?.let { { copy(it) } })
                }
            }
        }
    }
    AboutDialogs(dialog, host) { dialog = null }
}

@Composable
private fun AboutDialogs(dialog: AboutDialog?, host: AboutHost, onDismiss: () -> Unit) {
    when (dialog) {
        AboutDialog.LICENSE -> TextDialog(remember { host.license() }, onDismiss)
        AboutDialog.DEVICE ->
            TextDialog(
                AnnotatedString(host.deviceInfo),
                onDismiss,
                title = stringResource(Res.string.device_info),
                onCopy = { host.copy(host.deviceInfo) },
            )
        null -> Unit
    }
}

@Composable
private fun Header(host: AboutHost) {
    Column(
        Modifier.fillMaxWidth().padding(vertical = 16.dp),
        Arrangement.spacedBy(8.dp),
        Alignment.CenterHorizontally,
    ) {
        Image(
            painterResource(Res.drawable.ic_tubik_logo),
            contentDescription = null,
            Modifier.size(112.dp).clickable { host.share(AboutLinks.GITHUB) },
        )
        Text(
            stringResource(Res.string.app_name),
            style = MaterialTheme.typography.headlineSmall,
        )
        Card({ host.copy(host.version) }) {
            Text(
                host.version,
                Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                style = MaterialTheme.typography.labelMedium,
            )
        }
    }
}

@Composable
private fun LinkCard(card: AboutCard, onClick: () -> Unit, onLongClick: (() -> Unit)?) {
    Card(Modifier.fillMaxWidth()) {
        Row(
            Modifier.fillMaxWidth()
                .combinedClickable(onLongClick = onLongClick, onClick = onClick)
                .padding(16.dp),
            Arrangement.spacedBy(16.dp),
            Alignment.CenterVertically,
        ) {
            Icon(painterResource(card.icon), contentDescription = null, Modifier.size(24.dp))
            Text(stringResource(card.title))
        }
    }
}
