// Previews are only called by the generated screenshot tests; detekt recognizes @Preview itself but
// not multi-preview annotations, and one preview per screen exceeds the per-file function limit.
@file:Suppress("UnusedPrivateFunction", "TooManyFunctions")

package com.github.libretube.shared.ui.settings

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.tooling.preview.Preview
import com.github.libretube.data.settings.InMemorySettingsStore
import com.github.libretube.db.obj.LocalSubscription
import com.github.libretube.shared.ui.pin.ParentPinController
import com.github.libretube.shared.ui.pin.PinDialogMode
import com.github.libretube.shared.ui.pin.PinDialogState
import com.github.libretube.shared.ui.pin.PinError
import com.github.libretube.shared.ui.pin.PinForm
import com.github.libretube.shared.ui.pin.PinInput
import com.github.libretube.shared.ui.theme.TubikTheme
import com.github.libretube.util.AccessControl
import com.github.libretube.util.ChannelSettingSet
import com.github.libretube.util.InMemoryAccessControlStorage

private const val Night = 0x20
private const val LockoutSeconds = 30L

@Preview(name = "light")
@Preview(name = "dark", uiMode = Night)
@Preview(name = "largeFont", fontScale = 2f)
@Preview(name = "tablet", widthDp = 1000, heightDp = 700)
internal annotation class PreviewScreens

private object PreviewHost : SettingsHost {
    override val updateSummary = "Current version: v1.4.0 • Tap to check"
    override val showCrashLog = false
    override val platformDefaults = PlatformDefaults("portrait", "1", "2")

    override fun options(row: ChoiceRow): List<Option>? = null

    override fun onAction(row: SettingsAction) = Unit

    override fun onBackup(request: BackupRequest) = Unit

    override fun onAutoUpdateChange(enabled: Boolean) = Unit
}

private fun ruleSet(ids: String) = ChannelSettingSet({ ids }, {})

private fun previewControllers(): SettingsControllers {
    val optOuts = setOf("UC_1", "UC_GONE")
    val accessControl =
        AccessControl(
            InMemoryAccessControlStorage(
                musicRemovalEnabled = true,
                musicRemovalDisabledChannels = optOuts,
            ),
        )
    val pin = ParentPinController(accessControl)
    val rules = ChannelRuleSets(ruleSet("UC_1,UC_2"), ruleSet("UC_2"), ruleSet("UC_GONE"))
    val channelRules =
        ChannelRulesController(accessControl, pin, rules) { optOuts }
            .apply {
                load(
                    listOf(
                        LocalSubscription("UC_1", name = "Science Kids"),
                        LocalSubscription("UC_2", name = "Story Time"),
                    ),
                )
            }
    return SettingsControllers(
        SettingsController(InMemorySettingsStore()) {},
        SafetyController(accessControl, pin),
        channelRules,
        pin,
    )
}

@Composable
private fun PreviewScreen(destination: SettingsDestination) {
    TubikTheme(isSystemInDarkTheme()) {
        SettingsScreen(destination, previewControllers(), PreviewHost, {}, {})
    }
}

@PreviewScreens @Composable private fun MainPreview() = PreviewScreen(SettingsDestination.MAIN)

@PreviewScreens
@Composable
private fun GeneralPreview() = PreviewScreen(SettingsDestination.GENERAL)

@PreviewScreens
@Composable
private fun HistoryPreview() = PreviewScreen(SettingsDestination.HISTORY)

@PreviewScreens
@Composable
private fun AppearancePreview() = PreviewScreen(SettingsDestination.APPEARANCE)

@PreviewScreens
@Composable
private fun SponsorBlockPreview() = PreviewScreen(SettingsDestination.SPONSORBLOCK)

@PreviewScreens @Composable private fun PlayerPreview() = PreviewScreen(SettingsDestination.PLAYER)

@PreviewScreens
@Composable
private fun AudioVideoPreview() = PreviewScreen(SettingsDestination.AUDIO_VIDEO)

@PreviewScreens
@Composable
private fun NotificationsPreview() = PreviewScreen(SettingsDestination.NOTIFICATIONS)

@PreviewScreens @Composable private fun BackupPreview() = PreviewScreen(SettingsDestination.BACKUP)

@PreviewScreens
@Composable
private fun ChannelRulesPreview() = PreviewScreen(SettingsDestination.CHANNEL_RULES)

@Composable
private fun PreviewPin(state: PinDialogState) {
    TubikTheme(isSystemInDarkTheme()) {
        Surface(Modifier.fillMaxSize()) {
            // The form only: Robolectric never settles on a Compose dialog window.
            PinForm(state, remember { PinInput() })
        }
    }
}

@PreviewScreens
@Composable
private fun PinVerifyPreview() =
    PreviewPin(PinDialogState(PinDialogMode.VERIFY, PinError.LockedOut(LockoutSeconds)))

@PreviewScreens
@Composable
private fun PinSetupPreview() = PreviewPin(PinDialogState(PinDialogMode.SETUP))

@PreviewScreens
@Composable
private fun PinChangePreview() = PreviewPin(PinDialogState(PinDialogMode.CHANGE, PinError.Mismatch))
