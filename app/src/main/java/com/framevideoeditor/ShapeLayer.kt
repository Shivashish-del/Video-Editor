package com.framevideoeditor

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Matrix
import android.net.Uri
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import androidx.media3.common.OverlaySettings
import androidx.media3.common.util.Size
import androidx.media3.common.util.UnstableApi
import androidx.media3.effect.BitmapOverlay
import androidx.media3.effect.StaticOverlaySettings
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin

internal enum class ShapeKind(val label: String, val open: Boolean = false) {
    Circle("Circle"), RoundedSquare("Rounded square"), Plus("Plus"), Arc("Arc", true), Triangle("Triangle"),
    Pie("Pie"), Hexagon("Hexagon"), Flower("Flower"), Arrow("Diagonal arrow"), Trapezoid("Trapezoid"),
    Square("Square"), Star("Star"), Line("Line", true), Bar("Thick bar"), Corner("Angled corner")
}

internal data class ShapePose(
    val x: Float = 0f, val y: Float = 0f, val size: Float = .38f, val rotation: Float = 0f, val opacity: Float = 1f
) {
    fun value(channel: EditChannel): Float = when (channel) {
        EditChannel.ShapeX -> x
        EditChannel.ShapeY -> y
        EditChannel.ShapeSize -> size
        EditChannel.ShapeRotation -> rotation
        EditChannel.ShapeOpacity -> opacity
        else -> channel.neutral
    }

    fun changed(channel: EditChannel, value: Float): ShapePose = when (channel) {
        EditChannel.ShapeX -> copy(x = value)
        EditChannel.ShapeY -> copy(y = value)
        EditChannel.ShapeSize -> copy(size = value)
        EditChannel.ShapeRotation -> copy(rotation = value)
        EditChannel.ShapeOpacity -> copy(opacity = value)
        else -> this
    }
}

internal data class ShapeLayer(
    val id: String,
    val kind: ShapeKind,
    val startMs: Long,
    val endMs: Long,
    val color: Int = -1,
    val filled: Boolean = true,
    val pose: ShapePose = ShapePose(),
    val curves: EditCurves = emptyMap(),
    val fill: LayerFill? = null,
    val blend: LayerBlend = LayerBlend.Normal
) {
    val appearance: LayerFill get() = fill ?: LayerFill(color = color)

    fun visibleAt(timeMs: Long): Boolean = timeMs in startMs until endMs

    fun within(clipStart: Long, clipEnd: Long): ShapeLayer? {
        val start = maxOf(clipStart, startMs)
        val end = minOf(clipEnd, endMs)
        return if (end > start) copy(startMs = start, endMs = end) else null
    }

    fun at(timeMs: Long): ShapePose = curves.entries.fold(pose) { current, (channel, points) ->
        if (points.isEmpty()) current else current.changed(channel, points.valueAt(timeMs))
    }

    fun movedBy(dx: Float, dy: Float, timeMs: Long): ShapeLayer {
        val current = at(timeMs)
        val x = (current.x + dx).coerceIn(EditChannel.ShapeX.range)
        val y = (current.y + dy).coerceIn(EditChannel.ShapeY.range)
        fun apply(layer: ShapeLayer, channel: EditChannel, value: Float): ShapeLayer =
            if (channel in layer.curves) layer.copy(curves = layer.curves.withKey(
                channel, timeMs.coerceIn(layer.startMs, layer.endMs), value, layer.startMs, layer.pose.value(channel)
            )) else layer.copy(pose = layer.pose.changed(channel, value))
        return apply(apply(this, EditChannel.ShapeX, x), EditChannel.ShapeY, y)
    }
}

internal fun newShapeLayer(id: String, kind: ShapeKind, playhead: Long, clipStart: Long, clipEnd: Long): ShapeLayer? {
    if (clipEnd <= clipStart) return null
    val start = if (playhead >= clipEnd) maxOf(clipStart, clipEnd - 3_000)
    else playhead.coerceAtLeast(clipStart)
    return ShapeLayer(id, kind, start, minOf(clipEnd, start + 3_000), filled = !kind.open)
}

private fun Path.polygon(vararg points: Float) {
    moveTo(points[0], points[1])
    for (i in 2 until points.size step 2) lineTo(points[i], points[i + 1])
    close()
}

private fun Path.radial(count: Int, radiusAt: (Int) -> Float) {
    val points = FloatArray(count * 2)
    for (i in 0 until count) {
        val angle = -PI / 2 + 2 * PI * i / count
        val radius = radiusAt(i)
        points[i * 2] = (cos(angle) * radius).toFloat()
        points[i * 2 + 1] = (sin(angle) * radius).toFloat()
    }
    polygon(*points)
}

private val shapePaths by lazy {
    ShapeKind.entries.associateWith { kind ->
        val bounds = RectF(-.47f, -.47f, .47f, .47f)
        Path().apply {
            when (kind) {
                ShapeKind.Circle -> addCircle(0f, 0f, .47f, Path.Direction.CW)
                ShapeKind.RoundedSquare -> addRoundRect(bounds, .11f, .11f, Path.Direction.CW)
                ShapeKind.Square -> addRect(bounds, Path.Direction.CW)
                ShapeKind.Plus -> polygon(-.14f,-.48f,.14f,-.48f,.14f,-.14f,.48f,-.14f,.48f,.14f,.14f,.14f,
                    .14f,.48f,-.14f,.48f,-.14f,.14f,-.48f,.14f,-.48f,-.14f,-.14f,-.14f)
                ShapeKind.Arc -> addArc(bounds, 0f, 270f)
                ShapeKind.Triangle -> polygon(0f,-.48f,.48f,.43f,-.48f,.43f)
                ShapeKind.Pie -> {
                    moveTo(0f, 0f)
                    arcTo(bounds, -43f, 313f, false)
                    close()
                }
                ShapeKind.Hexagon -> radial(6) { .48f }
                ShapeKind.Flower -> radial(100) { i -> (.397 + .097 * cos(2 * PI * i / 20)).toFloat() }
                ShapeKind.Arrow -> {
                    polygon(-.51f,-.13f,.05f,-.13f,.05f,-.32f,.51f,0f,.05f,.32f,.05f,.13f,-.51f,.13f)
                    transform(Matrix().apply { setRotate(-45f) })
                }
                ShapeKind.Trapezoid -> polygon(-.42f,-.39f,.24f,-.39f,.48f,.43f,-.42f,.43f)
                ShapeKind.Star -> radial(10) { i -> if (i % 2 == 0) .49f else .23f }
                ShapeKind.Line -> {
                    moveTo(-.41f, .41f)
                    lineTo(.41f, -.41f)
                }
                ShapeKind.Bar -> {
                    addRect(-.54f, -.13f, .54f, .13f, Path.Direction.CW)
                    transform(Matrix().apply { setRotate(-45f) })
                }
                ShapeKind.Corner -> polygon(-.43f,-.44f,.02f,-.44f,.02f,-.01f,.48f,.43f,-.43f,.43f)
            }
        }
    }
}

internal data class RenderedShape(val layer: ShapeLayer, val pose: ShapePose)

internal fun Canvas.paintShape(kind: ShapeKind, x: Float, y: Float, size: Float, rotation: Float,
                               color: Int, opacity: Float, filled: Boolean) {
    renderShape(kind, x, y, size, rotation, LayerFill(color = color), null, opacity, filled)
}

internal fun Canvas.renderShape(
    kind: ShapeKind, x: Float, y: Float, size: Float, rotation: Float, appearance: LayerFill,
    image: Bitmap?, opacity: Float, filled: Boolean
) {
    if (size <= 0f || opacity <= 0f || appearance.mode == FillMode.None) return
    val depth = save()
    translate(x, y)
    rotate(rotation)
    scale(size, size)
    paintWithFill(appearance, image, RectF(-.5f, -.5f, .5f, .5f), opacity) { paint ->
        paint.style = if (filled && !kind.open) Paint.Style.FILL else Paint.Style.STROKE
        paint.strokeWidth = if (kind == ShapeKind.Arc) .077f else .057f
        paint.strokeCap = Paint.Cap.ROUND
        paint.strokeJoin = Paint.Join.ROUND
        drawPath(shapePaths.getValue(kind), paint)
    }
    restoreToCount(depth)
}

internal fun Canvas.paintClippedShapes(shapes: List<RenderedShape>, width: Float, height: Float, images: Map<Uri, Bitmap>) {
    val depth = save()
    clipRect(0f, 0f, width, height)
    val shortSide = minOf(width, height)
    for ((shape, pose) in shapes) {
        val appearance = shape.appearance
        val paintFill = if (appearance.mode == FillMode.None && !shape.filled && !shape.kind.open) {
            LayerFill(color = shape.color)
        } else appearance
        renderShape(shape.kind, (pose.x + 1f) * width / 2f, (1f - pose.y) * height / 2f,
            pose.size * shortSide, pose.rotation, paintFill, paintFill.imageUri?.let(images::get),
            pose.opacity, shape.filled)
    }
    restoreToCount(depth)
}

internal data class ExportShape(val layer: ShapeLayer, val startUs: Long, val endUs: Long)

@UnstableApi
internal class ShapesOverlay(private val shapes: List<ExportShape>, private val images: Map<Uri, Bitmap>, private val sourceMs: (Long) -> Long = { it / 1_000 }) : BitmapOverlay() {
    private var bitmap: Bitmap? = null
    private var canvas: Canvas? = null
    private var empty: Bitmap? = null
    private var rendered = emptyList<RenderedShape>()
    private var width = 1
    private var height = 1
    private var settings: OverlaySettings = StaticOverlaySettings.Builder().build()

    override fun configure(videoSize: Size) {
        super.configure(videoSize)
        bitmap?.recycle()
        bitmap = null
        canvas = null
        rendered = emptyList()
        val reduction = minOf(1f, 1920f / maxOf(videoSize.width, videoSize.height))
        width = (videoSize.width * reduction).roundToInt().coerceAtLeast(1)
        height = (videoSize.height * reduction).roundToInt().coerceAtLeast(1)
        settings = StaticOverlaySettings.Builder()
            .setScale(videoSize.width.toFloat() / width, videoSize.height.toFloat() / height)
            .build()
    }

    override fun getBitmap(presentationTimeUs: Long): Bitmap {
        val visible = shapes.mapNotNull { timed ->
            if (presentationTimeUs in timed.startUs until timed.endUs) {
                RenderedShape(timed.layer, timed.layer.at(sourceMs(presentationTimeUs)))
            } else null
        }
        if (visible.isEmpty()) return empty ?: Bitmap.createBitmap(1, 1, Bitmap.Config.ARGB_8888).also { empty = it }
        val raster = bitmap ?: Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888).also {
            bitmap = it
            canvas = Canvas(it)
        }
        if (visible != rendered) {
            raster.eraseColor(Color.TRANSPARENT)
            canvas?.paintClippedShapes(visible, width.toFloat(), height.toFloat(), images)
            rendered = visible
        }
        return raster
    }

    override fun getOverlaySettings(presentationTimeUs: Long): OverlaySettings = settings

    override fun release() {
        super.release()
        empty?.recycle()
        empty = null
        bitmap?.recycle()
        bitmap = null
        canvas = null
    }
}
