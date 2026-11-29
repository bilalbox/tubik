package com.github.libretube.extensions

import android.os.Bundle

/**
 * Temporary wrapper around deprecated [androidx.core.os.bundleOf] for legacy Android Fragment /
 * Activity bundle calls slated for removal in Plan 028 (Compose Multiplatform cutover).
 */
@Suppress("DEPRECATION")
internal fun legacyBundleOf(vararg pairs: Pair<String, Any?>): Bundle =
    androidx.core.os.bundleOf(*pairs)
