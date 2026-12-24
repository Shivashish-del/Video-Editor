package com.framevideoeditor

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.setProgress
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.dp
import kotlin.math.roundToLong

@Composable
internal fun ProjectTimeline(
    lengths: List<Long>,
    selected: Int,
    sourceOffsetMs: Long,
    onSeek: (Int, Long) -> Unit,
    modifier: Modifier = Modifier
) {
    val total = lengths.sum()
    if (total <= 0 || lengths.any { it <= 0 }) return
    val boundaries = remember(lengths) { lengths.runningFold(0L, Long::plus) }
    val playhead = boundaries.getOrElse(selected) { 0 } + sourceOffsetMs
    var scrub by remember(lengths) { mutableStateOf<Double?>(null) }
    val position = scrub ?: playhead.toDouble()
    val latestPlayhead by rememberUpdatedState(playhead)
    val seek by rememberUpdatedState(onSeek)
    val windowMs = maxOf(12_000L, total / 18)
    val tickMs = if (windowMs <= 12_000L) 2_000L else ((windowMs + 29_999L) / 30_000L) * 5_000L
    val colors = MaterialTheme.colorScheme
    val label = MaterialTheme.typography.labelSmall.copy(color = colors.onSurfaceVariant)
    val textMeasurer = rememberTextMeasurer()
    fun commit(time: Double) {
        val target = time.roundToLong().coerceIn(0L, total)
        val index = boundaries.indexOfFirst { it > target }.let { if (it < 0) lengths.lastIndex else it - 1 }
        seek(index, target - boundaries[index])
    }

    Canvas(
        modifier.fillMaxWidth().height(40.dp)
            .pointerInput(lengths, windowMs) {
                detectTapGestures { tap ->
                    commit(latestPlayhead + (tap.x / size.width - 0.5) * windowMs)
                }
            }
            .pointerInput(lengths, windowMs) {
                detectHorizontalDragGestures(
                    onDragStart = { scrub = latestPlayhead.toDouble() },
                    onDragCancel = { scrub = null },
                    onDragEnd = { scrub?.let(::commit); scrub = null }
                ) { change, distance ->
                    change.consume()
                    scrub = ((scrub ?: latestPlayhead.toDouble()) - distance.toDouble() / size.width * windowMs)
                        .coerceIn(0.0, total.toDouble())
                }
            }.semantics {
                contentDescription = "Timeline playhead"
                progressBarRangeInfo = ProgressBarRangeInfo(position.toFloat(), 0f..total.toFloat())
                setProgress { commit(it.toDouble()); true }
            }
    ) {
        fun x(time: Long) = (size.width / 2 + (time - position) * size.width / windowMs).toFloat()
        val start = (position - windowMs / 2).toLong().coerceAtLeast(0)
        val end = (position + windowMs / 2).toLong().coerceAtMost(total)
        val firstTick = (start / tickMs + if (start % tickMs == 0L) 0 else 1) * tickMs
        for (time in firstTick..end step tickMs) {
            val offset = x(time)
            val text = textMeasurer.measure(formatTime(time), label)
            val labelStart = (offset - text.size.width / 2f).coerceIn(0f, (size.width - text.size.width).coerceAtLeast(0f))
            drawText(text, topLeft = Offset(labelStart, 4.dp.toPx()))
            drawLine(colors.outline, Offset(offset, 22.dp.toPx()), Offset(offset, 27.dp.toPx()), 1.dp.toPx())
        }
        drawLine(colors.primary, Offset(size.width / 2, 21.dp.toPx()), Offset(size.width / 2, size.height), 2.dp.toPx())
    }
}
