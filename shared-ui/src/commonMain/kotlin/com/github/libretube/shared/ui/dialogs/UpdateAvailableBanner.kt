package com.github.libretube.shared.ui.dialogs

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.github.libretube.shared.ui.resources.Res
import com.github.libretube.shared.ui.resources.update_download_and_install
import com.github.libretube.shared.ui.resources.update_later
import com.github.libretube.shared.ui.theme.TubikTheme
import org.jetbrains.compose.resources.stringResource

/** Banner shown at the top of browse screens when an app update is available. */
@Composable
fun UpdateAvailableBanner(
    message: String,
    onDownload: () -> Unit,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
    actionLabel: String = stringResource(Res.string.update_download_and_install),
    dismissLabel: String = stringResource(Res.string.update_later),
) {
    Surface(
        color = MaterialTheme.colorScheme.secondaryContainer,
        modifier = modifier.fillMaxWidth(),
    ) {
        Row(
            Modifier.padding(horizontal = 16.dp, vertical = 8.dp).fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                message,
                style = MaterialTheme.typography.bodyMedium,
                modifier = Modifier.weight(1f),
            )
            TextButton(onDownload) { Text(actionLabel) }
            TextButton(onDismiss) { Text(dismissLabel) }
        }
    }
}

@Preview
@Composable
private fun UpdateAvailableBannerPreview() {
    TubikTheme(darkTheme = false) {
        UpdateAvailableBanner("Tubik 0.4.0 is available", {}, {})
    }
}

@Preview
@Composable
private fun UpdateAvailableBannerDarkPreview() {
    TubikTheme(darkTheme = true) {
        UpdateAvailableBanner("Tubik 0.4.0 is available", {}, {})
    }
}
