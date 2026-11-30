package com.github.libretube.shared.ui.browse

import org.jetbrains.compose.resources.DrawableResource
import org.jetbrains.compose.resources.StringResource

data class SheetItem(
    val title: StringResource,
    val icon: DrawableResource? = null,
    /** The current value, if selecting this changes one. */
    val detail: StringResource? = null,
    val onSelect: () -> Unit,
)
