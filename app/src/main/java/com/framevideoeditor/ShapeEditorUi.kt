package com.framevideoeditor

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp

@Composable
internal fun ShapePicker(onDismiss: () -> Unit, onSelect: (ShapeKind) -> Unit) {
    val colors = MaterialTheme.colorScheme
    AlertDialog(onDismissRequest = onDismiss, title = { Text("Add shape") }, text = {
        Column(Modifier.heightIn(max = 425.dp).verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(6.dp)) {
            ShapeKind.entries.chunked(3).forEach { row ->
                Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    row.forEach { kind ->
                        Surface(onClick = { onSelect(kind) }, modifier = Modifier.weight(1f),
                            shape = RoundedCornerShape(8.dp), color = colors.surfaceVariant) {
                            Column(Modifier.fillMaxWidth().padding(vertical = 7.dp),
                                horizontalAlignment = Alignment.CenterHorizontally) {
                                Canvas(Modifier.size(34.dp)) {
                                    drawContext.canvas.nativeCanvas.paintShape(kind, size.width / 2, size.height / 2,
                                        size.minDimension * .86f, 0f, colors.onSurface.toArgb(), 1f, true)
                                }
                                Spacer(Modifier.height(4.dp))
                                Text(kind.label, Modifier.fillMaxWidth().padding(horizontal = 2.dp),
                                    maxLines = 2, minLines = 2, textAlign = TextAlign.Center,
                                    style = MaterialTheme.typography.labelSmall)
                            }
                        }
                    }
                }
            }
        }
    }, confirmButton = { TextButton(onClick = onDismiss) { Text("Cancel") } })
}

private fun shapeAt(shapes: List<RenderedShape>, point: Offset, size: IntSize): RenderedShape? =
    shapes.asReversed().firstOrNull { (_, pose) ->
        val center = Offset((pose.x + 1f) * size.width / 2f, (1f - pose.y) * size.height / 2f)
        (point - center).getDistance() <= minOf(size.width, size.height) * pose.size * .59f
    }

@Composable
internal fun ShapePreview(
    layers: List<ShapeLayer>, timeMs: Long, selectedId: String?, editable: Boolean, paintArtwork: Boolean = true,
    onSelect: (ShapeLayer) -> Unit, onDragBegin: () -> Unit,
    onMove: (String, Float, Float) -> Unit
) {
    val shapeFrames = layers.filter { it.visibleAt(timeMs) }.map { RenderedShape(it, it.at(timeMs)) }
    val images = if (paintArtwork) rememberFillBitmaps(layers.mapNotNull { layer ->
        layer.fill?.takeIf { it.mode == FillMode.Image }?.imageUri
    }.toSet()) else emptyMap()
    val frames by rememberUpdatedState(shapeFrames)
    val select by rememberUpdatedState(onSelect)
    val begin by rememberUpdatedState(onDragBegin)
    val move by rememberUpdatedState(onMove)
    val accent = MaterialTheme.colorScheme.primary
    val gestures = if (editable) Modifier.pointerInput(Unit) {
        detectTapGestures { point -> shapeAt(frames, point, size)?.let { select(it.layer) } }
    }.pointerInput(Unit) {
        var target: String? = null
        detectDragGestures(onDragStart = { point ->
            val picked = shapeAt(frames, point, size)
            target = picked?.layer?.id
            picked?.let { select(it.layer); begin() }
        }) { change, delta ->
            target?.let { id ->
                change.consume()
                move(id, delta.x * 2f / size.width.coerceAtLeast(1), -delta.y * 2f / size.height.coerceAtLeast(1))
            }
        }
    } else Modifier
    Canvas(Modifier.fillMaxSize().clipToBounds().then(gestures)) {
        if (paintArtwork) drawContext.canvas.nativeCanvas.paintClippedShapes(shapeFrames, size.width, size.height, images)
        if (editable) shapeFrames.firstOrNull { it.layer.id == selectedId }?.pose?.let { pose ->
            val center = Offset((pose.x + 1f) * size.width / 2f, (1f - pose.y) * size.height / 2f)
            val side = size.minDimension * pose.size
            val guide = Size(side, side)
            drawRect(accent, topLeft = center - Offset(side / 2, side / 2), size = guide, style = Stroke(1.dp.toPx()))
        }
    }
}
