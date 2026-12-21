package com.framevideoeditor

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.unit.dp
import com.framevideoeditor.domain.*

@Composable
fun TimelineScrubber(
    durationMs: Long,
    positionMs: Long,
    range: TimelineRange,
    onPositionChange: (Long) -> Unit,
    onRangeChange: (TimelineRange) -> Unit,
    modifier: Modifier = Modifier
) {
    var zoom by remember { mutableFloatStateOf(80f) }
    var scrollMs by remember { mutableLongStateOf(0L) }
    val viewport = TimelineViewport(durationMs, zoom, scrollMs)
    BoxWithConstraints(modifier.height(54.dp).background(Color(0xFF171920), RoundedCornerShape(8.dp))) {
        Canvas(Modifier.fillMaxSize().pointerInput(durationMs, zoom, scrollMs, range) {
            detectTransformGestures { _, _, scale, _ -> zoom = (zoom * scale).coerceIn(24f, 480f) }
        }.pointerInput(durationMs, zoom, scrollMs, range) {
            detectDragGestures { change, amount ->
                change.consume()
                val time = playheadFromPixel(viewport, amount.x + viewport.pixelAt(positionMs), durationMs, listOf(SnapPoint(range.startMs, "start"), SnapPoint(range.endMs, "end")))
                onPositionChange(time)
            }
        }) {
            val startX = viewport.pixelAt(range.startMs).coerceIn(0f, size.width)
            val endX = viewport.pixelAt(range.endMs).coerceIn(0f, size.width)
            val playX = viewport.pixelAt(positionMs).coerceIn(0f, size.width)
            drawRect(Color(0xFF35D8C4), Offset(startX, 0f), androidx.compose.ui.geometry.Size((endX - startX).coerceAtLeast(2f), size.height))
            drawLine(Color.White, Offset(playX, 0f), Offset(playX, size.height), 3f)
            drawLine(Color(0xFFFFD166), Offset(startX, 0f), Offset(startX, size.height), 7f)
            drawLine(Color(0xFFFFD166), Offset(endX, 0f), Offset(endX, size.height), 7f)
        }
        Text(formatTimelineTime(positionMs) + " / " + formatTimelineTime(durationMs), color = Color.White, modifier = Modifier.padding(8.dp))
    }
}

private fun formatTimelineTime(ms: Long): String {
    val totalSeconds = ms.coerceAtLeast(0L) / 1000L
    return "%d:%02d".format(totalSeconds / 60L, totalSeconds % 60L)
}
