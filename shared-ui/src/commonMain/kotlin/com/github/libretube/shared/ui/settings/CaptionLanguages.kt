package com.github.libretube.shared.ui.settings

import com.github.libretube.shared.ui.resources.Res
import com.github.libretube.shared.ui.resources.none
import java.util.Locale

/** None, then every language the system can name. */
fun captionLanguageOptions(): List<Option> =
    listOf(Option("", label = Res.string.none)) +
        Locale.getAvailableLocales()
            .filter { it.language.isNotEmpty() }
            .distinctBy { it.language }
            .map { Option(it.language, text = it.displayLanguage) }
            .sortedBy { it.text }
