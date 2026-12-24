package com.framevideoeditor

import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import androidx.compose.foundation.ScrollState
import kotlin.math.roundToInt

internal fun clipDropIndex(from: Int, displacementPx: Float, stridePx: Float, count: Int): Int =
    (from + (displacementPx / stridePx).roundToInt()).coerceIn(0, count - 1)

@Composable
internal fun rememberClipDrag(clips: List<Clip>, scroll: ScrollState, onMove: (Int, Int) -> Unit): (Int) -> Modifier {
    val density = LocalDensity.current
    // Card (136), join button (48), and the two gaps (4 each).
    val stride = with(density) { 192.dp.toPx() }
    val edge = with(density) { 42.dp.toPx() }
    val move by rememberUpdatedState(onMove)
    var drag by remember(clips) { mutableStateOf<ClipDrag?>(null) }
    val activeIndex = drag?.index
    LaunchedEffect(activeIndex, scroll, edge) {
        if (activeIndex == null) return@LaunchedEffect
        while (true) {
            withFrameNanos {
                drag?.let { current ->
                    val viewport = scroll.viewportSize
                    if (viewport > 0) {
                        val finger = current.index * stride + current.fingerOffset + current.distance - current.initialScroll
                        val left = ((edge - finger) / edge).coerceIn(0f, 1f)
                        val right = ((finger - viewport + edge) / edge).coerceIn(0f, 1f)
                        scroll.dispatchRawDelta((right - left) * edge / 5f)
                    }
                }
            }
        }
    }
    return { index ->
        val current = drag
        val distance = current?.let { it.distance + scroll.value - it.initialScroll } ?: 0f
        val target = if (current == null) index else clipDropIndex(current.index, distance, stride, clips.size)
        val translation = when {
            index == current?.index -> distance.coerceIn(-index * stride, (clips.lastIndex - index) * stride)
            current != null && index > current.index && index <= target -> -stride
            current != null && index < current.index && index >= target -> stride
            else -> 0f
        }
        if (clips.size < 2) Modifier else Modifier
            .zIndex(if (current?.index == index) 1f else 0f)
            .graphicsLayer { translationX = translation }
            .pointerInput(clips, index, stride, scroll) {
                detectHorizontalDragGestures(
                    onDragStart = { drag = ClipDrag(index, it.x, scroll.value) },
                    onDragCancel = { drag = null },
                    onDragEnd = {
                        val finished = drag
                        drag = null
                        if (finished != null) {
                            val destination = clipDropIndex(index, finished.distance + scroll.value - finished.initialScroll, stride, clips.size)
                            if (destination != index) move(index, destination)
                        }
                    }
                ) { change, delta ->
                    change.consume()
                    drag = drag?.let { it.copy(distance = it.distance + delta) }
                }
            }
    }
}

private data class ClipDrag(val index: Int, val fingerOffset: Float, val initialScroll: Int, val distance: Float = 0f)
