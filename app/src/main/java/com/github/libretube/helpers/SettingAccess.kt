package com.github.libretube.helpers

import com.github.libretube.domain.settings.AppSettings
import com.github.libretube.domain.settings.SettingValue

/** The stored value of this setting in the app's own preferences. */
internal var <T> SettingValue<T>.value: T
    get() = read(PreferenceHelper.settingsStore)
    set(value) = write(PreferenceHelper.settingsStore, value)

internal val seekStepMillis: Long
    get() = AppSettings.seekStepMillis(PreferenceHelper.settingsStore)

internal val captionLanguage: String?
    get() = AppSettings.captionLanguage(PreferenceHelper.settingsStore)
