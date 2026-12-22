package com.framevideoeditor

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.util.VelocityTracker
import androidx.compose.ui.unit.dp
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.platform.testTag
import com.framevideoeditor.domain.TimelineRange
import kotlin.math.abs

@Composable
fun TimedOverlayTrack(
    label: String,
    range: TimelineRange,
    durationMs: Long,
    selected: Boolean,
    onSelect: () -> Unit,
    onRangeChange: (TimelineRange) -> Unit,
    modifier: Modifier = Modifier
) {
    val currentRange by rememberUpdatedState(range)
    val updateRange by rememberUpdatedState(onRangeChange)
    Row(modifier.height(42.dp), verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
        Text(label, color = if (selected) Color.White else Color(0xFF9295A1), modifier = Modifier.width(52.dp))
        Canvas(Modifier.weight(1f).height(34.dp).testTag("overlay-track-$label").clipToBounds()
            .background(Color(0xFF171920), RoundedCornerShape(5.dp))
            .semantics { stateDescription = "$label in ${range.startMs} ms, out ${range.endMs} ms" }
            .pointerInput(durationMs) {
                awaitEachGesture {
                    val down = awaitFirstDown(requireUnconsumed = false)
                    onSelect()
                    val initialRange = currentRange
                    val scale = size.width / durationMs.coerceAtLeast(1L).toFloat()
                    val left = initialRange.startMs * scale
                    val right = initialRange.endMs * scale
                    val side = when {
                        abs(down.position.x - left) < 18.dp.toPx() -> -1
                        abs(down.position.x - right) < 18.dp.toPx() -> 1
                        down.position.x in left..right -> 0
                        else -> -2
                    }
                    if (side == -2) return@awaitEachGesture
                    var previous = down.position.x
                    var totalDeltaMs = 0L
                    while (true) {
                        val event = awaitPointerEvent()
                        val change = event.changes.firstOrNull { it.id == down.id } ?: break
                        if (!change.pressed) break
                        val dx = change.position.x - previous
                        previous = change.position.x
                        totalDeltaMs += (dx / scale).toLong()
                        val updated = when (side) {
                            -1 -> initialRange.withStart(initialRange.startMs + totalDeltaMs, durationMs)
                            1 -> initialRange.withEnd(initialRange.endMs + totalDeltaMs, durationMs)
                            else -> {
                                val start = (initialRange.startMs + totalDeltaMs).coerceIn(0, (durationMs - initialRange.durationMs).coerceAtLeast(0))
                                TimelineRange(start, start + initialRange.durationMs)
                            }
                        }
                        if (updated != currentRange) updateRange(updated)
                        change.consume()
                    }
                }
            }) {
            val left = (range.startMs / durationMs.coerceAtLeast(1L).toFloat()) * size.width
            val right = (range.endMs / durationMs.coerceAtLeast(1L).toFloat()) * size.width
            val color = if (selected) Color(0xFF7255A5) else Color(0xFF53446F)
            drawRoundRect(color, Offset(left, 2.dp.toPx()), androidx.compose.ui.geometry.Size((right - left).coerceAtLeast(3.dp.toPx()), size.height - 4.dp.toPx()), androidx.compose.ui.geometry.CornerRadius(5.dp.toPx()))
            drawLine(Color(0xFFD9C7FF), Offset(left, 0f), Offset(left, size.height), 3.dp.toPx())
            drawLine(Color(0xFFD9C7FF), Offset(right, 0f), Offset(right, size.height), 3.dp.toPx())
        }
    }
}
