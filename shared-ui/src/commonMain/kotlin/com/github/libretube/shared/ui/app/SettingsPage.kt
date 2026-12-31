package com.github.libretube.shared.ui.app

import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.ui.Modifier
import com.github.libretube.db.obj.LocalSubscription
import com.github.libretube.shared.ui.about.AboutHost
import com.github.libretube.shared.ui.browse.BrowseLayout
import com.github.libretube.shared.ui.navigation.Destination
import com.github.libretube.shared.ui.pin.ParentPinDialog
import com.github.libretube.shared.ui.settings.SettingsControllers
import com.github.libretube.shared.ui.settings.SettingsDestination
import com.github.libretube.shared.ui.settings.SettingsHost
import com.github.libretube.shared.ui.settings.SettingsNavigation
import com.github.libretube.shared.ui.settings.SettingsScreen
import kotlinx.coroutines.launch

/** What the platform adds to the Settings. */
class SettingsParts(
    val controllers: SettingsControllers,
    val host: SettingsHost,
    val about: AboutHost,
    val lock: SettingsLock,
    val subscriptions: suspend () -> List<LocalSubscription>,
)

/** One page of the Settings. Until they are unlocked it shows nothing but the PIN prompt. */
internal class SettingsPage(
    env: PageEnv,
    private val page: SettingsDestination,
    private val parts: SettingsParts,
) : BrowsePage(env) {
    private val lock = parts.lock

    private val listState = LazyListState()

    override val scrollToTop: suspend () -> Unit = { listState.animateScrollToItem(0) }

    private val navigation =
        SettingsNavigation(
            open = { browse.open(Destination.Settings(it)) },
            switch = { browse.switchSettings(it) },
        )

    @Composable
    override fun Screen(layout: BrowseLayout) {
        Surface(Modifier.fillMaxSize()) {
            if (lock.isUnlocked) {
                SideEffect(Unit) { onUnlocked() }
                SettingsScreen(
                    page,
                    parts.controllers,
                    parts.host,
                    parts.about,
                    navigation,
                    listState = listState,
                    bottomPadding = layout.bottomPadding,
                )
            }
        }
        // the only one for the lock and for what it protects, so there are never two prompts
        ParentPinDialog(lock.pin)
    }

    override fun onShown() {
        lock.request(onCancelled = browse::leaveSettings)
        if (lock.isUnlocked) refresh()
    }

    private fun onUnlocked() {
        refresh()
        if (lock.takeUpdate()) parts.host.offerUpdate()
    }

    /** Much of it can be changed elsewhere, such as in the settings of the device. */
    private fun refresh() {
        parts.controllers.safety.refresh()
        parts.controllers.settings.refresh()
        parts.host.refresh()
        scope.launch { parts.controllers.channelRules.load(parts.subscriptions()) }
    }
}
