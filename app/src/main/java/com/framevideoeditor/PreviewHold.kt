package com.framevideoeditor

import android.graphics.Bitmap
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.view.PixelCopy
import android.view.SurfaceView
import androidx.compose.runtime.*
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import kotlinx.coroutines.Job

/** Keep just one small copy while Media3 replaces a source on the same surface. */
internal class PreviewHold {
    var image by mutableStateOf<ImageBitmap?>(null)
        private set
    var request by mutableStateOf<(() -> Unit)?>(null)
    var applied: List<androidx.media3.common.Effect>? = null
    @Volatile var frameUs = androidx.media3.common.C.TIME_UNSET
    var effectsEnabled = false
    var pending: Job? = null
    private var serial = 0
    private var copying = false
    fun rendered() {
        serial++
        image = null
    }
    fun capture(view: SurfaceView?) {
        if (Build.VERSION.SDK_INT < 24 || view == null || copying || image != null ||
            !view.holder.surface.isValid || view.width <= 0 || view.height <= 0) return
        val scale = minOf(1f,512f/maxOf(view.width,view.height))
        val token = serial
        val target = Bitmap.createBitmap((view.width*scale).toInt().coerceAtLeast(1),
            (view.height*scale).toInt().coerceAtLeast(1),Bitmap.Config.ARGB_8888)
        copying = true
        try {
            PixelCopy.request(view,target,{ result ->
                copying = false
                if (token == serial && result == PixelCopy.SUCCESS) image = target.asImageBitmap()
                else target.recycle()
            },Handler(Looper.getMainLooper()))
        } catch (_: IllegalArgumentException) {
            copying = false
            target.recycle()
        }
    }
}
