package com.framevideoeditor

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp

internal data class ControlTile(
    val label: String,
    val icon: ImageVector,
    val value: String? = null,
    val selected: Boolean = false,
    val onSelect: () -> Unit
)

@Composable
internal fun ControlTiles(tiles: List<ControlTile>) {
    val colors = MaterialTheme.colorScheme
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        tiles.chunked(3).forEach { row ->
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                row.forEach { tile ->
                    Surface(
                        onClick = tile.onSelect,
                        modifier = Modifier.weight(1f),
                        shape = RoundedCornerShape(11.dp),
                        color = if (tile.selected) Color(0xFF183438) else colors.surfaceVariant,
                        contentColor = if (tile.selected) colors.primary else colors.onSurface,
                        border = BorderStroke(1.dp, if (tile.selected) colors.primary else colors.outlineVariant)
                    ) {
                        Column(
                            Modifier.heightIn(min = 54.dp).padding(horizontal = 7.dp, vertical = 6.dp),
                            verticalArrangement = Arrangement.Center
                        ) {
                            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                                Icon(tile.icon, null, Modifier.size(17.dp))
                                Spacer(Modifier.weight(1f))
                                tile.value?.let { Text(it, style = MaterialTheme.typography.labelSmall, maxLines = 1) }
                            }
                            Spacer(Modifier.height(4.dp))
                            Text(tile.label, style = MaterialTheme.typography.labelSmall,
                                maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun ThinEditorSlider(
    label: String,
    value: Float,
    range: ClosedFloatingPointRange<Float>,
    onChange: (Float) -> Unit,
    modifier: Modifier = Modifier,
    onFinished: (() -> Unit)? = null,
    reference: Float = range.start
) {
    val colors = MaterialTheme.colorScheme
    fun fraction(number: Float) = ((number - range.start) / (range.endInclusive - range.start)).coerceIn(0f, 1f)
    Slider(
        value = value,
        onValueChange = onChange,
        valueRange = range,
        onValueChangeFinished = onFinished,
        modifier = modifier.fillMaxWidth().height(34.dp).semantics { contentDescription = label },
        thumb = {
            Box(Modifier.size(16.dp).clip(CircleShape).background(colors.primary))
        },
        track = { state ->
            BoxWithConstraints(Modifier.fillMaxWidth().height(4.dp).clip(CircleShape).background(colors.outlineVariant)) {
                val current = fraction(state.value)
                val origin = fraction(reference)
                Box(Modifier.offset(x = maxWidth * minOf(current, origin))
                    .width(maxWidth * kotlin.math.abs(current - origin)).fillMaxHeight().background(colors.primary))
            }
        }
    )
}

@Composable
internal fun EditValue(
    label: String,
    displayValue: String,
    value: Float,
    range: ClosedFloatingPointRange<Float>,
    onStart: () -> Unit,
    onChange: (Float) -> Unit,
    reference: Float = range.start,
    keyButton: (@Composable () -> Unit)? = null
) {
    var adjusting by remember(label) { mutableStateOf(false) }
    Column {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text(label, style = MaterialTheme.typography.labelLarge, modifier = Modifier.weight(1f))
            Text(displayValue, color = MaterialTheme.colorScheme.primary, style = MaterialTheme.typography.labelMedium)
            keyButton?.invoke()
        }
        ThinEditorSlider(label, value, range, onChange = {
            if (it != value) {
                if (!adjusting) { adjusting = true; onStart() }
                onChange(it)
            }
        }, onFinished = { adjusting = false }, reference = reference)
    }
}

@Composable
internal fun KeyframeStrip(
    points: List<EditKeyframe>,
    startMs: Long,
    endMs: Long,
    positionMs: Long,
    onSeek: (Long) -> Unit
) {
    if (points.isEmpty() || endMs <= startMs) return
    val colors = MaterialTheme.colorScheme
    val duration = endMs - startMs
    val lowest = points.minOf { it.value }
    val span = (points.maxOf { it.value } - lowest).coerceAtLeast(.001f)
    Canvas(Modifier.fillMaxWidth().height(40.dp).clip(RoundedCornerShape(7.dp)).background(colors.surfaceVariant)
        .pointerInput(startMs, endMs, points) {
            detectTapGestures { point ->
                val target = startMs + (duration * (point.x / size.width).coerceIn(0f, 1f)).toLong()
                val nearest = points.minByOrNull { kotlin.math.abs(it.timeMs - target) }
                onSeek(nearest?.timeMs?.coerceIn(startMs, endMs) ?: target)
            }
        }.padding(horizontal = 5.dp, vertical = 4.dp)) {
        fun x(time: Long) = ((time - startMs).toFloat() / duration).coerceIn(0f, 1f) * size.width
        fun y(value: Float) = if (span == .001f) size.height / 2f else size.height - (value - lowest) / span * size.height
        val visible = listOf(EditKeyframe(startMs, points.valueAt(startMs))) +
            points.filter { it.timeMs in (startMs + 1) until endMs } +
            EditKeyframe(endMs, points.valueAt(endMs))
        visible.zipWithNext().forEach { (a, b) ->
            drawLine(colors.primary, Offset(x(a.timeMs), y(a.value)), Offset(x(b.timeMs), y(b.value)), 1.5.dp.toPx())
        }
        points.filter { it.timeMs in startMs..endMs }.forEach { key ->
            drawCircle(colors.primary, 3.dp.toPx(), Offset(x(key.timeMs), y(key.value)))
        }
        drawLine(colors.onSurfaceVariant, Offset(x(positionMs), 0f), Offset(x(positionMs), size.height), 1.dp.toPx())
    }
}

@Composable
internal fun SpeedCurveGraph(
    points: List<SpeedPoint>,
    selected: Int,
    onSelect: (Int) -> Unit,
    onDragStart: () -> Unit,
    onChange: (List<SpeedPoint>) -> Unit
) {
    val latestPoints by rememberUpdatedState(points)
    val select by rememberUpdatedState(onSelect)
    val startEdit by rememberUpdatedState(onDragStart)
    val changePoints by rememberUpdatedState(onChange)
    var dragging by remember { mutableIntStateOf(-1) }
    val colors = MaterialTheme.colorScheme
    Canvas(Modifier.fillMaxWidth().height(112.dp).background(colors.surfaceVariant, RoundedCornerShape(9.dp))
        .padding(9.dp)
        .pointerInput(Unit) {
            detectTapGestures { tap ->
                select(latestPoints.indices.minByOrNull { kotlin.math.abs(latestPoints[it].progress - tap.x / size.width) } ?: 0)
            }
        }
        .pointerInput(Unit) {
            detectDragGestures(
                onDragStart = { touch ->
                    dragging = latestPoints.indices.minByOrNull {
                        val point = latestPoints[it]
                        val x = point.progress * size.width
                        val y = (4f - point.speed) / 3.75f * size.height
                        (x - touch.x) * (x - touch.x) + (y - touch.y) * (y - touch.y)
                    } ?: -1
                    if (dragging >= 0) {
                        startEdit()
                        select(dragging)
                    }
                },
                onDragEnd = { dragging = -1 },
                onDragCancel = { dragging = -1 }
            ) { change, _ ->
                val current = latestPoints
                if (dragging in current.indices) {
                    val point = current[dragging]
                    val progress = if (dragging == 0 || dragging == current.lastIndex) point.progress else {
                        val low = current[dragging - 1].progress
                        val high = current[dragging + 1].progress
                        val margin = minOf(.008f, (high - low) / 3f)
                        (change.position.x / size.width).coerceIn(low + margin, high - margin)
                    }
                    val speed = (4f - change.position.y / size.height * 3.75f).coerceIn(.25f, 4f)
                    changePoints(current.toMutableList().also { it[dragging] = SpeedPoint(progress, speed) })
                    change.consume()
                }
            }
        }) {
        val oneX = size.height * (4f - 1f) / 3.75f
        drawLine(colors.outline, Offset(0f, oneX), Offset(size.width, oneX), 1.dp.toPx())
        val coordinates = points.map { Offset(it.progress * size.width, (4f - it.speed) / 3.75f * size.height) }
        coordinates.zipWithNext().forEach { (a, b) -> drawLine(colors.primary, a, b, 2.dp.toPx()) }
        coordinates.forEachIndexed { index, point ->
            drawCircle(if (index == selected) colors.onSurface else colors.primary, 5.dp.toPx(), point)
        }
    }
}
