package com.github.libretube.ui.activities

import android.os.Bundle
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.ComposeView
import androidx.lifecycle.lifecycleScope
import com.github.libretube.constants.IntentData
import com.github.libretube.helpers.ImageHelper
import com.github.libretube.shared.ui.about.ZoomableImage
import com.github.libretube.ui.base.BaseActivity
import com.github.libretube.ui.compose.AppTheme
import kotlinx.coroutines.launch

/** An activity that allows you to zoom an image */
class ZoomableImageActivity : BaseActivity() {
    private var image by mutableStateOf<ImageBitmap?>(null)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val view = ComposeView(this)
        setContentView(view)
        view.setContent { AppTheme(this) { ZoomableImage(image) } }
        val url = intent.getStringExtra(IntentData.bitmapUrl) ?: return
        lifecycleScope.launch {
            image = ImageHelper.getImage(this@ZoomableImageActivity, url)?.asImageBitmap()
        }
    }
}
