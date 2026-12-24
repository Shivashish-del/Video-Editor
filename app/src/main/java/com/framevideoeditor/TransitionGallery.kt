package com.framevideoeditor

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import kotlin.math.roundToInt

@Composable
internal fun TransitionGallery(left: Clip, right: Clip, onSelect: (ClipTransition) -> Unit) {
    val before = rememberClipFrame(left.uri, (left.endMs - 250).coerceAtLeast(left.startMs))
    val after = rememberClipFrame(right.uri, right.startMs)
    GalleryGrid(ClipTransition.entries) { transition, modifier ->
        GalleryCard(transition.label, null, left.join.type == transition, modifier,
            preview = { TransitionSample(before, after, transition) }) { onSelect(transition) }
    }
}

@Composable
private fun TransitionSample(before: ImageBitmap?, after: ImageBitmap?, transition: ClipTransition) {
    Canvas(Modifier.fillMaxSize()) {
        val middle = size.width / 2
        fun frame(bitmap: ImageBitmap?, left: Float, right: Float, zoom: Float = 1f) {
            if (bitmap == null || right <= left) return
            val scale = maxOf((right - left) / bitmap.width, size.height / bitmap.height) * zoom
            val width = (bitmap.width * scale).roundToInt()
            val height = (bitmap.height * scale).roundToInt()
            clipRect(left, 0f, right, size.height) {
                drawImage(bitmap,
                    dstOffset = IntOffset(((left + right - width) / 2).roundToInt(), ((size.height - height) / 2).roundToInt()),
                    dstSize = IntSize(width.coerceAtLeast(1), height.coerceAtLeast(1)))
            }
        }
        when (transition) {
            ClipTransition.Cut -> {
                frame(before, 0f, middle)
                frame(after, middle, size.width)
                drawLine(Color.White, Offset(middle, 0f), Offset(middle, size.height), 2f)
            }
            ClipTransition.Dip, ClipTransition.DipWhite, ClipTransition.Zoom -> {
                val zoom = if (transition == ClipTransition.Zoom) 1.4f else 1f
                frame(before, 0f, middle, zoom)
                frame(after, middle, size.width, zoom)
                val tint = if (transition == ClipTransition.DipWhite) Color.White else Color.Black
                drawRect(brush = androidx.compose.ui.graphics.Brush.horizontalGradient(
                    0f to Color.Transparent, .5f to tint, 1f to Color.Transparent))
            }
            ClipTransition.Slide -> {
                frame(before, -size.width * .18f, middle - size.width * .08f)
                frame(after, middle + size.width * .08f, size.width * 1.18f)
            }
            ClipTransition.SlideUp -> {
                clipRect(bottom = size.height * .43f) { frame(before, 0f, size.width) }
                clipRect(top = size.height * .57f) { frame(after, 0f, size.width) }
            }
        }
    }
}
