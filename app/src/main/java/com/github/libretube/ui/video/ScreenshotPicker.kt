package com.github.libretube.ui.video

import android.content.Intent
import android.graphics.Bitmap
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.view.PixelCopy
import android.view.SurfaceView
import androidx.activity.result.contract.ActivityResultContracts.CreateDocument
import androidx.appcompat.app.AppCompatActivity
import androidx.core.graphics.createBitmap
import androidx.lifecycle.lifecycleScope
import com.github.libretube.R
import com.github.libretube.helpers.IntentHelper
import com.google.android.material.snackbar.Snackbar
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Saves pictures of the video. Construct it together with [activity]. */
internal class ScreenshotPicker(private val activity: AppCompatActivity) {
    private var bitmap: Bitmap? = null

    private val createFile =
        activity.registerForActivityResult(CreateDocument("image/png")) { uri ->
            val taken = bitmap
            bitmap = null
            if (uri == null || taken == null) return@registerForActivityResult
            activity.lifecycleScope.launch {
                withContext(Dispatchers.IO) {
                    activity.contentResolver.openOutputStream(uri)?.use {
                        taken.compress(Bitmap.CompressFormat.PNG, QUALITY, it)
                    }
                }
                offerToShare(uri)
            }
        }

    fun take(surface: SurfaceView, name: String) {
        val taken = createBitmap(surface.width, surface.height)
        PixelCopy.request(
            surface,
            taken,
            {
                bitmap = taken
                createFile.launch(name)
            },
            Handler(Looper.getMainLooper()),
        )
    }

    private fun offerToShare(uri: Uri) {
        val root = activity.window.decorView
        Snackbar.make(root, R.string.screenshot_saved, SHOWN_MILLIS)
            .setAction(R.string.share) {
                val intent =
                    Intent(Intent.ACTION_SEND)
                        .setType("image/png")
                        .putExtra(Intent.EXTRA_STREAM, uri)
                IntentHelper.share(activity, intent)
            }
            .show()
    }

    private companion object {
        const val QUALITY = 100
        const val SHOWN_MILLIS = 2500
    }
}
