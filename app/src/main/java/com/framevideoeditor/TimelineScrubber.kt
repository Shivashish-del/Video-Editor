package com.framevideoeditor

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.unit.dp
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import com.framevideoeditor.domain.*
import kotlin.math.abs

// At minimum zoom the entire source fits on either side of the fixed playhead.
private fun centeredViewport(durationMs: Long, positionMs: Long, halfWidth: Float, zoom: Float) =
    TimelineViewport(durationMs, halfWidth * 0.9f * zoom * 1000f / durationMs, positionMs)

@Composable
fun TimelineScrubber(
    durationMs: Long,
    positionMs: Long,
    range: TimelineRange,
    onPositionChange: (Long) -> Unit,
    onRangeChange: (TimelineRange) -> Unit,
    modifier: Modifier = Modifier,
    onDragStart: () -> Unit = {}
) {
    var zoom by remember(durationMs) { mutableFloatStateOf(1f) }
    var draft by remember { mutableStateOf<TimelineRange?>(null) }
    val currentRange by rememberUpdatedState(range)
    val currentPosition by rememberUpdatedState(positionMs)
    val pause by rememberUpdatedState(onDragStart)
    val seek by rememberUpdatedState(onPositionChange)
    val commit by rememberUpdatedState(onRangeChange)
    Box(modifier.semantics {
        stateDescription = "In ${range.startMs} ms, out ${range.endMs} ms, playhead $positionMs ms"
    }.height(54.dp).background(Color(0xFF171920), RoundedCornerShape(8.dp))) {
        Canvas(Modifier.fillMaxSize().clipToBounds().pointerInput(durationMs) {
            awaitEachGesture {
                val down = awaitFirstDown(requireUnconsumed = false)
                val original = currentRange
                if (!original.isValid(durationMs)) return@awaitEachGesture
                val center = size.width / 2f
                val view = centeredViewport(durationMs, currentPosition, center, zoom)
                val start = view.pixelAt(original.startMs)
                val end = view.pixelAt(original.endMs)
                val x = down.position.x - center
                val left = abs(x - start) <= abs(x - end)
                val edge = if (left) start else end
                val trim = abs(x - edge) <= 18.dp.toPx()
                val snaps = listOf(SnapPoint(original.startMs, "in"), SnapPoint(original.endMs, "out"))
                var pinch = false
                var dragging = false
                try {
                    while (true) {
                        val event = awaitPointerEvent()
                        if (event.changes.any { it.isConsumed }) break
                        if (event.changes.count { it.pressed } >= 2) {
                            pinch = true
                            draft = null
                            zoom = (zoom * event.calculateZoom()).coerceIn(1f, 128f)
                            event.changes.forEach { it.consume() }
                        }
                        if (pinch) {
                            if (event.changes.none { it.pressed }) break
                            continue
                        }
                        val change = event.changes.firstOrNull { it.id == down.id } ?: break
                        if (!change.pressed) {
                            draft?.takeIf { it != original }?.let(commit)
                            break
                        }
                        val dx = change.position.x - down.position.x
                        if (!dragging && abs(dx) < viewConfiguration.touchSlop) continue
                        if (!dragging) pause()
                        dragging = true
                        change.consume()
                        if (trim) {
                            draft = trimHandleFromPixel(view, edge + dx, original, durationMs, left)
                        } else {
                            seek(playheadFromPixel(view, -dx, durationMs, snaps))
                        }
                    }
                } finally {
                    draft = null
                }
            }
        }) {
            val visible = draft ?: range
            val playX = size.width / 2f
            val viewport = centeredViewport(durationMs, positionMs, playX, zoom)
            val startX = playX + viewport.pixelAt(visible.startMs)
            val endX = playX + viewport.pixelAt(visible.endMs)
            drawRect(Color(0xFF35D8C4), Offset(startX, 0f), androidx.compose.ui.geometry.Size((endX - startX).coerceAtLeast(2f), size.height))
            drawLine(Color.White, Offset(playX, 0f), Offset(playX, size.height), 3f)
            drawLine(Color(0xFFFFD166), Offset(startX, 0f), Offset(startX, size.height), 7f)
            drawLine(Color(0xFFFFD166), Offset(endX, 0f), Offset(endX, size.height), 7f)
        }
        val label = draft?.let { "In ${it.startMs} ms   Out ${it.endMs} ms" }
            ?: "${formatTimelineTime(positionMs)} / ${formatTimelineTime(durationMs)}"
        Text(label, color = Color.White, modifier = Modifier.padding(8.dp))
    }
}

private fun formatTimelineTime(ms: Long): String {
    val totalSeconds = ms.coerceAtLeast(0L) / 1000L
    return "%d:%02d".format(totalSeconds / 60L, totalSeconds % 60L)
}
