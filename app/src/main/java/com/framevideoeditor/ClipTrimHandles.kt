package com.framevideoeditor

import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import kotlin.math.roundToLong

internal fun draggedTrimTime(
    isStart: Boolean, startMs: Long, endMs: Long, sourceDurationMs: Long,
    dragFraction: Float
): Long {
    val spanMs = endMs - startMs
    val minimumLength = minOf(100L, spanMs)
    val delta = (dragFraction.toDouble() * spanMs.coerceIn(1_000, 60_000)).roundToLong()
    return if (isStart) (startMs + delta).coerceIn(0L, endMs - minimumLength)
    else (endMs + delta).coerceIn(startMs + minimumLength, sourceDurationMs)
}

@Composable
internal fun ClipTrimHandles(clip: Clip, sourceDurationMs: Long, showStart: Boolean, showEnd: Boolean, onBegin: () -> Unit, onTrim: (Long, Long, Boolean) -> Unit) {
    val begin by rememberUpdatedState(onBegin)
    val commit by rememberUpdatedState(onTrim)
    val colors = MaterialTheme.colorScheme
    var pending by remember(clip) { mutableStateOf<Long?>(null) }
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val cardWidth = maxWidth
        listOf(true, false).forEach { isStart ->
            if (if (isStart) !showStart else !showEnd) return@forEach
            Box(
                Modifier.align(if (isStart) Alignment.CenterStart else Alignment.CenterEnd)
                    .width(20.dp).fillMaxHeight()
                    .semantics { contentDescription = if (isStart) "Drag to trim clip start" else "Drag to trim clip end" }
                    .pointerInput(clip, sourceDurationMs, cardWidth, isStart) {
                        var distance = 0f
                        val width = cardWidth.toPx().coerceAtLeast(1f)
                        detectHorizontalDragGestures(
                            onDragStart = { distance = 0f; begin() },
                            onDragCancel = { pending = null },
                            onDragEnd = {
                                val target = pending
                                pending = null
                                if (target != null) {
                                    if (isStart) commit(target, clip.endMs, true)
                                    else commit(clip.startMs, target, false)
                                }
                            }
                        ) { change, delta ->
                            change.consume()
                            distance += delta
                            pending = draggedTrimTime(isStart, clip.startMs, clip.endMs, sourceDurationMs, distance / width)
                        }
                    },
                contentAlignment = Alignment.Center
            ) {
                Box(Modifier.size(10.dp, 28.dp).background(colors.primary, RoundedCornerShape(4.dp)),
                    contentAlignment = Alignment.Center) {
                    Box(Modifier.size(2.dp, 11.dp).background(colors.onPrimary, RoundedCornerShape(1.dp)))
                }
            }
        }
        pending?.let { time ->
            Text(formatTime(time), Modifier.align(Alignment.Center)
                .background(colors.surface, RoundedCornerShape(4.dp)).padding(horizontal = 6.dp, vertical = 3.dp),
                style = MaterialTheme.typography.labelSmall)
        }
    }
}
