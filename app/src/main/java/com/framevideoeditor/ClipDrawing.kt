package com.framevideoeditor

import android.graphics.Bitmap
import android.graphics.Canvas as NativeCanvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PathMeasure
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
import androidx.media3.effect.StaticOverlaySettings
import kotlin.math.roundToInt

internal enum class DrawMode { Freehand, Vector }

internal data class DrawPoint(val x: Float, val y: Float)
internal data class DrawPath(
    val points: List<DrawPoint>, val color: Int, val width: Float,
    val closed: Boolean = false, val filled: Boolean = false
)

internal data class DrawingFinish(val progress: Float = 1f, val tint: Float = 0f, val taper: Float = 0f)

internal fun VideoLook.drawingFinish(progressKeyed: Boolean = false): DrawingFinish = DrawingFinish(
    progress = strengths[FinishEffect.DrawingProgress] ?: if (progressKeyed) 0f else 1f,
    tint = value(EditChannel.StrokeColor),
    taper = value(EditChannel.StrokeTaper)
)

private fun tintStroke(base: Int, amount: Float): Int {
    fun mix(from: Int, to: Int) = (from + (to - from) * amount).roundToInt()
    return android.graphics.Color.argb(android.graphics.Color.alpha(base), mix((base ushr 16) and 255, 0x35),
        mix((base ushr 8) and 255, 0xd8), mix(base and 255, 0xe6))
}

internal fun NativeCanvas.paintDrawPaths(paths: List<DrawPath>, width: Float, height: Float,
                                        finish: DrawingFinish = DrawingFinish()) {
    if (finish.progress <= 0f) return
    val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
    }
    val section = Path()
    val measure = PathMeasure()
    for (shape in paths) {
        val first = shape.points.firstOrNull() ?: continue
        paint.color = tintStroke(shape.color, finish.tint)
        val stroke = minOf(width, height) * shape.width
        paint.strokeWidth = stroke
        val finishedFill = shape.closed && shape.filled && finish.progress >= 1f
        paint.style = if (finishedFill) Paint.Style.FILL else Paint.Style.STROKE
        val x = first.x * width
        val y = first.y * height
        if (shape.points.size == 1) {
            paint.style = Paint.Style.FILL
            drawCircle(x, y, stroke / 2 * finish.progress, paint)
            continue
        }
        val path = Path().apply {
            moveTo(x, y)
            shape.points.drop(1).forEach { lineTo(it.x * width, it.y * height) }
            if (shape.closed) close()
        }
        if (finishedFill || (finish.progress >= 1f && finish.taper == 0f)) {
            drawPath(path, paint)
            continue
        }
        measure.setPath(path, false)
        val end = measure.length * finish.progress
        val parts = if (finish.taper > 0f) 24 else 1
        for (part in 0 until parts) {
            val from = end * part / parts
            val to = end * (part + 1) / parts
            paint.strokeWidth = stroke * (1f - finish.taper * .93f * to / measure.length.coerceAtLeast(1f))
            section.reset()
            if (measure.getSegment(from, to, section, true)) drawPath(section, paint)
        }
    }
}

@UnstableApi
internal class DrawingOverlay(private val shapes: List<DrawPath>, private val finishAt: (Long) -> DrawingFinish = { DrawingFinish() }) : BitmapOverlay() {
    private var width = 1
    private var height = 1
    private var raster: Bitmap? = null
    private var last: DrawingFinish? = null
    private var settings = StaticOverlaySettings.Builder().build()

    override fun configure(videoSize: Size) {
        super.configure(videoSize)
        raster?.recycle()
        raster = null
        last = null
        val reduction = minOf(1f, 1920f / maxOf(videoSize.width, videoSize.height))
        width = (videoSize.width * reduction).roundToInt().coerceAtLeast(1)
        height = (videoSize.height * reduction).roundToInt().coerceAtLeast(1)
        settings = StaticOverlaySettings.Builder().setScale(videoSize.width.toFloat() / width, videoSize.height.toFloat() / height).build()
    }

    override fun getBitmap(presentationTimeUs: Long): Bitmap {
        val bitmap = raster ?: Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888).also { raster = it }
        val finish = finishAt(presentationTimeUs)
        if (finish != last) {
            bitmap.eraseColor(android.graphics.Color.TRANSPARENT)
            NativeCanvas(bitmap).paintDrawPaths(shapes, width.toFloat(), height.toFloat(), finish)
            last = finish
        }
        return bitmap
    }

    override fun getOverlaySettings(presentationTimeUs: Long) = settings

    override fun release() {
        super.release()
        raster?.recycle()
        raster = null
    }
}

@Composable
internal fun DrawingLayer(
    paths: List<DrawPath>, mode: DrawMode?, draft: DrawPath?, finish: DrawingFinish = DrawingFinish(),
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
        drawContext.canvas.nativeCanvas.paintDrawPaths(paths, size.width, size.height, finish)
        if (drawing != null) drawContext.canvas.nativeCanvas.paintDrawPaths(listOf(drawing), size.width, size.height)
        if (mode == DrawMode.Vector) {
            draft?.points?.forEach {
                val point = Offset(it.x * size.width, it.y * size.height)
                drawCircle(Color(0xFF212734), 5.dp.toPx(), point)
                drawCircle(Color.Cyan, 3.dp.toPx(), point)
            }
        }
    }
}
