package com.github.libretube.ui.base

import android.os.Bundle
import com.github.libretube.R

/** Hosts what a test shows. */
class ThemedActivity : BaseActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        setTheme(R.style.Theme_Red)
        super.onCreate(savedInstanceState)
    }
}
