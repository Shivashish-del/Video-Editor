package com.framevideoeditor

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.BitmapShader
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Shader
import android.net.Uri
import androidx.compose.runtime.Composable
import androidx.compose.runtime.produceState
import androidx.compose.ui.platform.LocalContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin

internal enum class FillMode(val label: String) {
    None("None"), Solid("Solid"), Gradient("Gradient"), Image("Image")
}

internal enum class ImageFillFit(val label: String) {
    Fill("Fill"), Fit("Fit"), Stretch("Stretch")
}

internal data class LayerFill(
    val mode: FillMode = FillMode.Solid,
    val color: Int = -1,
    val gradientEnd: Int = 0xFF35D8E6.toInt(),
    val angle: Float = 0f,
    val imageUri: Uri? = null,
    val imageFit: ImageFillFit = ImageFillFit.Fill
)

internal data class FillPlacement(val width: Float, val height: Float) {
    val left: Float get() = (1f - width) * .5f
    val top: Float get() = (1f - height) * .5f
}

internal fun ImageFillFit.placement(imageAspect: Float, layerAspect: Float): FillPlacement {
    if (this == ImageFillFit.Stretch) return FillPlacement(1f, 1f)
    val ratio = imageAspect / layerAspect
    val width = if (this == ImageFillFit.Fill) maxOf(1f, ratio) else minOf(1f, ratio)
    return FillPlacement(width, width / ratio)
}

internal fun readFillBitmap(context: Context, uri: Uri): Bitmap? = runCatching {
    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    context.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, bounds) }
    if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return@runCatching null
    val options = BitmapFactory.Options()
    while (maxOf(bounds.outWidth, bounds.outHeight) / options.inSampleSize.coerceAtLeast(1) > 2_048) {
        options.inSampleSize = 2 * options.inSampleSize.coerceAtLeast(1)
    }
    context.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, options) }
}.getOrNull()

@Composable
internal fun rememberFillBitmaps(uris: Set<Uri>): Map<Uri, Bitmap> {
    val context = LocalContext.current
    return produceState<Map<Uri, Bitmap>>(emptyMap(), uris) {
        val missing = uris - value.keys
        val next = withContext(Dispatchers.IO) {
            missing.mapNotNull { uri -> readFillBitmap(context, uri)?.let { uri to it } }.toMap()
        }
        value = value.filterKeys { it in uris } + next
    }.value
}

internal const val IMAGE_LAYER_FRACTION = .38f

// Bounds and placement are shared by the shape painter, preview, and export.
internal inline fun Canvas.paintWithFill(
    fill: LayerFill, bitmap: Bitmap?, bounds: RectF, opacity: Float = 1f, draw: (Paint) -> Unit
) {
    if (fill.mode == FillMode.None) return
    val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    var clip: RectF? = null
    when (fill.mode) {
        FillMode.None -> return
        FillMode.Solid -> paint.color = fill.color
        FillMode.Gradient -> {
            val radians = Math.toRadians(fill.angle.toDouble())
            val dx = cos(radians).toFloat()
            val dy = sin(radians).toFloat()
            val span = (abs(dx) * bounds.width() + abs(dy) * bounds.height()) / 2f
            val x = bounds.centerX()
            val y = bounds.centerY()
            paint.shader = LinearGradient(x - dx * span, y - dy * span, x + dx * span, y + dy * span,
                fill.color, fill.gradientEnd, Shader.TileMode.CLAMP)
        }
        FillMode.Image -> {
            val source = bitmap ?: return
            val placement = fill.imageFit.placement(source.width.toFloat() / source.height, bounds.width() / bounds.height())
            val x = bounds.left + placement.left * bounds.width()
            val y = bounds.top + placement.top * bounds.height()
            val width = placement.width * bounds.width()
            val height = placement.height * bounds.height()
            paint.shader = BitmapShader(source, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP).apply {
                setLocalMatrix(Matrix().apply {
                    setScale(width / source.width, height / source.height)
                    postTranslate(x, y)
                })
            }
            if (fill.imageFit == ImageFillFit.Fit) clip = RectF(x, y, x + width, y + height)
        }
    }
    paint.alpha = (paint.alpha * opacity).roundToInt().coerceIn(0, 255)
    val depth = save()
    if (clip != null) clipRect(clip)
    draw(paint)
    restoreToCount(depth)
}

internal fun Canvas.paintFillRectangle(fill: LayerFill, bitmap: Bitmap?, width: Float, height: Float) {
    if (width <= 0 || height <= 0) return
    val bounds = RectF(0f, 0f, width, height)
    paintWithFill(fill, bitmap, bounds) { drawRect(bounds, it) }
}

@Composable
internal fun rememberBlendRasters(artworks: Set<BlendArtwork>): Map<BlendArtwork, Bitmap> {
    val context = LocalContext.current
    return produceState<Map<BlendArtwork, Bitmap>>(emptyMap(), artworks) {
        val missing = artworks - value.keys
        val created = withContext(Dispatchers.IO) {
            val images = missing.mapNotNull { it.fill.takeIf { fill -> fill.mode == FillMode.Image }?.imageUri }
                .distinct().associateWith { readFillBitmap(context, it) }
            missing.mapNotNull { art ->
                art.raster(art.fill.imageUri?.let(images::get))?.let { art to it }
            }.toMap()
        }
        value = value.filterKeys { it in artworks } + created
    }.value
}
