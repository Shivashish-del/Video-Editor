package com.framevideoeditor

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.framevideoeditor.domain.*
import kotlin.math.abs
import kotlin.math.roundToLong

@Composable
fun TimelineScrubber(
    durationMs: Long,
    positionMs: Long,
    range: TimelineRange,
    onPositionChange: (Long) -> Unit,
    onRangeChange: (TimelineRange) -> Unit,
    modifier: Modifier = Modifier
) {
    if (!range.isValid(durationMs)) return
    var zoom by remember { mutableFloatStateOf(80f) }
    var draft by remember { mutableStateOf<TimelineRange?>(null) }
    val currentPosition by rememberUpdatedState(positionMs)
    val seek by rememberUpdatedState(onPositionChange)
    val commit by rememberUpdatedState(onRangeChange)
    val haptics = LocalHapticFeedback.current
    val tickPaint = remember { android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG) }
    Column(modifier) {
        Text("${formatTimelineTime(positionMs)} / ${formatTimelineTime(durationMs)}",
            color = Color.White, modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp))
        Canvas(Modifier.fillMaxWidth().height(58.dp).background(Color(0xFF171920), RoundedCornerShape(8.dp))
            .pointerInput(durationMs, range) {
                awaitEachGesture {
                    val down = awaitFirstDown()
                    val origin = currentPosition
                    val center = size.width / 2f
                    fun xAt(time: Long) = center + (time - origin) * zoom / 1000f
                    val startDistance = abs(down.position.x - xAt(range.startMs))
                    val endDistance = abs(down.position.x - xAt(range.endMs))
                    val trim = down.position.y >= 24.dp.toPx() &&
                        minOf(startDistance, endDistance) <= 14.dp.toPx()
                    val startHandle = startDistance <= endDistance
                    val snaps = listOf(SnapPoint(range.startMs, "start"), SnapPoint(range.endMs, "end"))
                    var moved = 0f
                    var pinching = false
                    var lastSnap: Long? = null
                    try {
                        do {
                            val event = awaitPointerEvent()
                            if (event.changes.count { it.pressed } > 1) {
                                pinching = true
                                draft = null
                                zoom = (zoom * event.calculateZoom()).coerceIn(24f, 480f)
                                event.changes.forEach { it.consume() }
                            } else if (!pinching) {
                                val change = event.changes.firstOrNull { it.id == down.id }
                                if (change != null && change.pressed) {
                                    moved += change.positionChange().x
                                    if (moved != 0f) change.consume()
                                    val delta = (moved / zoom * 1000f).roundToLong()
                                    if (trim) {
                                        draft = if (startHandle) range.withStart(range.startMs + delta, durationMs)
                                            else range.withEnd(range.endMs + delta, durationMs)
                                    } else if (moved != 0f) {
                                        val raw = (origin - delta).coerceIn(0, durationMs)
                                        val snap = nearestSnap(raw, snaps, (8.dp.toPx() / zoom * 1000f).toLong())
                                        if (snap != null && lastSnap != snap.timeMs) haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                                        lastSnap = snap?.timeMs
                                        seek(snap?.timeMs ?: raw)
                                    }
                                }
                            }
                        } while (event.changes.any { it.pressed })
                        draft?.takeIf { it != range }?.let(commit)
                    } finally {
                        draft = null
                    }
                }
            }) {
            val center = size.width / 2f
            fun xAt(time: Long) = center + (time - positionMs) * zoom / 1000f
            val active = draft ?: range
            val top = 24.dp.toPx()
            val startX = xAt(active.startMs)
            val endX = xAt(active.endMs)
            val left = startX.coerceIn(0f, size.width)
            val right = endX.coerceIn(0f, size.width)
            if (right > left) {
                drawRect(Color(0xFF214C54), Offset(left, top), androidx.compose.ui.geometry.Size(right - left, size.height - top))
            }
            listOf(startX, endX).filter { it in 0f..size.width }.forEach { x ->
                drawLine(Color(0xFF35D8E4), Offset(x, top), Offset(x, size.height), 5.dp.toPx())
            }
            val visibleStart = (positionMs - (center / zoom * 1000f).toLong()).coerceAtLeast(0)
            val visibleEnd = (positionMs + (center / zoom * 1000f).toLong()).coerceAtMost(durationMs)
            val step = listOf(1000L, 2000L, 5000L, 10000L).firstOrNull { it * zoom / 1000f >= 44.dp.toPx() } ?: 30000L
            tickPaint.color = android.graphics.Color.LTGRAY
            tickPaint.textSize = 10.sp.toPx()
            for (time in (visibleStart / step * step)..visibleEnd step step) {
                val x = xAt(time)
                if (x < 0) continue
                drawLine(Color.Gray, Offset(x, top - 6.dp.toPx()), Offset(x, top), 1.dp.toPx())
                drawIntoCanvas { it.nativeCanvas.drawText(formatTimelineTime(time), x + 3.dp.toPx(), top - 8.dp.toPx(), tickPaint) }
            }
            drawLine(Color.White, Offset(center, 0f), Offset(center, size.height), 2.dp.toPx())
        }
    }
}

private fun formatTimelineTime(ms: Long): String {
    val totalSeconds = ms.coerceAtLeast(0L) / 1000L
    return "%d:%02d".format(totalSeconds / 60L, totalSeconds % 60L)
}
