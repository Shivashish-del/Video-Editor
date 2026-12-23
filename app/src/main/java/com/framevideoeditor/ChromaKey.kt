package com.framevideoeditor

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import androidx.media3.common.util.GlUtil
import androidx.media3.common.util.UnstableApi

internal enum class KeyColor(val label: String, val rgb: FloatArray) {
    Green("Green", floatArrayOf(0f, 1f, 0f)),
    Blue("Blue", floatArrayOf(0f, .03f, 1f)),
    Pink("Magenta", floatArrayOf(1f, 0f, 1f));
}

internal data class ChromaKey(
    val enabled: Boolean = false,
    val color: KeyColor = KeyColor.Green,
    val tolerance: Float = .35f,
    val softness: Float = .2f,
    val backdrop: Uri? = null
) {
    fun at(curves: EditCurves, timeMs: Long) = if (!enabled) this else copy(
        tolerance = curves.value(EditChannel.KeyTolerance, timeMs, tolerance),
        softness = curves.value(EditChannel.KeySoftness, timeMs, softness)
    )
}

/** Keeps only the current backdrop texture, owned by the video processing thread. */
@UnstableApi
internal class BackdropTexture(private val context: Context) {
    private var loadedUri: Uri? = null
    var id = 0
        private set
    var aspect = 1f
        private set

    fun load(uri: Uri?) {
        if (uri == loadedUri) return
        release()
        loadedUri = uri
        val bitmap = uri?.let(::decode) ?: return
        try {
            id = GlUtil.createTexture(bitmap)
            aspect = bitmap.width.toFloat() / bitmap.height
        } finally {
            bitmap.recycle()
        }
    }

    private fun decode(uri: Uri): Bitmap? = runCatching {
        val options = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        context.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, options) }
        var sample = 1
        while (maxOf(options.outWidth, options.outHeight) / sample > 1280) sample *= 2
        options.inJustDecodeBounds = false
        options.inSampleSize = sample
        options.inPreferredConfig = Bitmap.Config.ARGB_8888
        context.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, options) }
    }.getOrNull()

    fun release() {
        if (id != 0) GlUtil.deleteTexture(id)
        id = 0
        loadedUri = null
    }
}
