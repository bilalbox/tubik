package com.github.libretube.shared.ui.video

import com.github.libretube.shared.ui.resources.Res
import com.github.libretube.shared.ui.resources.allowlist_link_blocked
import org.jetbrains.compose.resources.getString

/** Why a link isn't opened. */
suspend fun blockedLinkMessage(): String = getString(Res.string.allowlist_link_blocked)
