package com.framevideoeditor

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.*
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.unit.dp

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
    var scrub by remember(lengths) { mutableFloatStateOf(-1f) }
    val position = if (scrub < 0) playhead.toFloat().coerceIn(0f, total.toFloat()) else scrub
    val accent = MaterialTheme.colorScheme.primary
    val idle = MaterialTheme.colorScheme.surfaceVariant
    Column(modifier) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text("Project · source time", style = MaterialTheme.typography.labelMedium)
            Text("${formatTime(position.toLong())} / ${formatTime(total)}", style = MaterialTheme.typography.labelMedium)
        }
        Canvas(Modifier.fillMaxWidth().height(12.dp).padding(top = 4.dp)) {
            lengths.indices.forEach { index ->
                val start = size.width * (boundaries[index].toDouble() / total).toFloat()
                val end = size.width * (boundaries[index + 1].toDouble() / total).toFloat()
                drawRect(if (index == selected) accent else idle, Offset(start, 0f), Size((end - start - 1.dp.toPx()).coerceAtLeast(0f), size.height))
            }
        }
        Slider(
            value = position,
            valueRange = 0f..total.toFloat(),
            onValueChange = { scrub = it },
            onValueChangeFinished = {
                if (scrub >= 0f) {
                    val target = scrub.toLong().coerceIn(0L, total)
                    val index = boundaries.indexOfFirst { it > target }.let { if (it < 0) lengths.lastIndex else it - 1 }
                    scrub = -1f
                    onSeek(index, target - boundaries[index])
                }
            }
        )
    }
}
