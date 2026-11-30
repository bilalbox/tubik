package com.github.libretube.shared.ui.theme

import androidx.compose.ui.tooling.preview.Preview

private const val Night = 0x20

@Preview(name = "light")
@Preview(name = "dark", uiMode = Night)
@Preview(name = "largeFont", fontScale = 2f)
@Preview(name = "tablet", widthDp = 1000, heightDp = 700)
internal annotation class PreviewScreens
