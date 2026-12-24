package com.framevideoeditor

import android.graphics.Bitmap
import android.graphics.Canvas as NativeCanvas
import android.graphics.Paint
import android.graphics.Path
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.unit.dp
import androidx.media3.common.util.Size
import androidx.media3.common.util.UnstableApi
import androidx.media3.effect.BitmapOverlay

internal enum class DrawMode { Freehand, Vector }

internal data class DrawPoint(val x: Float, val y: Float)
internal data class DrawPath(
    val points: List<DrawPoint>, val color: Int, val width: Float,
    val closed: Boolean = false, val filled: Boolean = false
)

private fun NativeCanvas.paintDrawPaths(paths: List<DrawPath>, width: Float, height: Float) {
    val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
    }
    for (shape in paths) {
        val first = shape.points.firstOrNull() ?: continue
        paint.color = shape.color
        paint.strokeWidth = minOf(width, height) * shape.width
        paint.style = if (shape.closed && shape.filled) Paint.Style.FILL else Paint.Style.STROKE
        val x = first.x * width
        val y = first.y * height
        if (shape.points.size == 1) {
            paint.style = Paint.Style.FILL
            drawCircle(x, y, paint.strokeWidth / 2, paint)
        } else {
            val path = Path()
            path.moveTo(x, y)
            shape.points.drop(1).forEach { path.lineTo(it.x * width, it.y * height) }
            if (shape.closed) path.close()
            drawPath(path, paint)
        }
    }
}

@UnstableApi
internal class DrawingOverlay(private val shapes: List<DrawPath>) : BitmapOverlay() {
    private lateinit var size: Size
    private var raster: Bitmap? = null

    override fun configure(videoSize: Size) {
        super.configure(videoSize)
        if (raster != null) {
            raster?.recycle()
            raster = null
        }
        size = videoSize
    }

    override fun getBitmap(presentationTimeUs: Long): Bitmap = raster ?: Bitmap.createBitmap(size.width, size.height, Bitmap.Config.ARGB_8888)
        .also { bitmap ->
            NativeCanvas(bitmap).paintDrawPaths(shapes, size.width.toFloat(), size.height.toFloat())
            raster = bitmap
        }

    override fun release() {
        super.release()
        raster?.recycle()
        raster = null
    }
}

@Composable
internal fun DrawingLayer(
    paths: List<DrawPath>, mode: DrawMode?, draft: DrawPath?,
    onVectorPoint: (DrawPoint) -> Unit, onMoveVectorPoint: (Int, DrawPoint) -> Unit,
    onFreehand: (List<DrawPoint>) -> Unit
) {
    val addPoint by rememberUpdatedState(onVectorPoint)
    val movePoint by rememberUpdatedState(onMoveVectorPoint)
    val addStroke by rememberUpdatedState(onFreehand)
    val nodes by rememberUpdatedState(draft?.points.orEmpty())
    var stroke by remember(mode) { mutableStateOf<List<DrawPoint>>(emptyList()) }
    fun normalized(point: Offset, width: Int, height: Int) =
        DrawPoint((point.x / width.coerceAtLeast(1)).coerceIn(0f, 1f), (point.y / height.coerceAtLeast(1)).coerceIn(0f, 1f))
    val gestures = when (mode) {
        DrawMode.Vector -> Modifier.pointerInput(mode) {
            detectTapGestures { addPoint(normalized(it, size.width, size.height)) }
        }.pointerInput(mode) {
            var vertex = -1
            val hit = 26.dp.toPx()
            detectDragGestures(onDragStart = { at ->
                vertex = nodes.indices.minByOrNull { i ->
                    (Offset(nodes[i].x * size.width, nodes[i].y * size.height) - at).getDistance()
                }?.takeIf { i -> (Offset(nodes[i].x * size.width, nodes[i].y * size.height) - at).getDistance() <= hit } ?: -1
            }) { change, _ ->
                if (vertex >= 0) {
                    change.consume()
                    movePoint(vertex, normalized(change.position, size.width, size.height))
                }
            }
        }
        DrawMode.Freehand -> Modifier.pointerInput(mode) {
            detectDragGestures(
                onDragStart = { stroke = listOf(normalized(it, size.width, size.height)) },
                onDragCancel = { stroke = emptyList() },
                onDragEnd = { if (stroke.isNotEmpty()) addStroke(stroke); stroke = emptyList() }
            ) { change, _ ->
                change.consume()
                val point = normalized(change.position, size.width, size.height)
                if (stroke.size < 1_500 && point != stroke.lastOrNull()) stroke = stroke + point
            }
        }.pointerInput(mode) {
            detectTapGestures { addStroke(listOf(normalized(it, size.width, size.height))) }
        }
        null -> Modifier
    }
    Canvas(Modifier.fillMaxSize().then(gestures)) {
        val drawing = when (mode) {
            DrawMode.Freehand -> draft?.copy(points = stroke)
            DrawMode.Vector -> draft
            null -> null
        }
        drawContext.canvas.nativeCanvas.paintDrawPaths(paths + listOfNotNull(drawing), size.width, size.height)
        if (mode == DrawMode.Vector) {
            draft?.points?.forEach {
                val point = Offset(it.x * size.width, it.y * size.height)
                drawCircle(Color(0xFF212734), 5.dp.toPx(), point)
                drawCircle(Color.Cyan, 3.dp.toPx(), point)
            }
        }
    }
}
