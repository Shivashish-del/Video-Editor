package com.framevideoeditor

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import kotlin.math.roundToInt

@Composable
internal fun ToneCurvePanel(tones: ToneCurves, onStart: () -> Unit,
    onEdit: (ToneChannel, List<TonePoint>) -> Unit) {
    var channel by remember { mutableStateOf(ToneChannel.Master) }
    val points = tones[channel] ?: identityTone
    var selected by remember(channel) { mutableIntStateOf(-1) }
    val latest by rememberUpdatedState(points)
    val commit by rememberUpdatedState(onEdit)
    val begin by rememberUpdatedState(onStart)
    val ink = when (channel) {
        ToneChannel.Master -> Color.White
        ToneChannel.Red -> Color(0xFFFF6778)
        ToneChannel.Green -> Color(0xFF5CE98F)
        ToneChannel.Blue -> Color(0xFF72B4FF)
    }
    Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(5.dp)) {
        ToneChannel.entries.forEach { item ->
            FilterChip(channel == item, { channel = item }, label = { Text(item.name) })
        }
    }
    val point = points.getOrNull(selected)
    Text(if (point == null) "Tap to add a point · Drag to adjust" else "Input  ${point.x}      Output  ${point.y}",
        style = MaterialTheme.typography.labelMedium)
    fun nearest(at: Offset, width: Int, height: Int, radius: Float): Int {
        fun dist(p: TonePoint) = (at - Offset(p.x / 255f * width, (255 - p.y) / 255f * height)).getDistance()
        return latest.indices.minByOrNull { dist(latest[it]) }?.takeIf { dist(latest[it]) <= radius } ?: -1
    }
    val path = remember(points) {
        Path().apply {
            moveTo(0f, 255f-points.first().y)
            for (i in 1..255) lineTo(i.toFloat(), 255f-points.sampleTone(i.toFloat()))
        }
    }
    Canvas(Modifier.fillMaxWidth().height(207.dp).background(Color(0xFF101820), RoundedCornerShape(10.dp))
        .semantics { contentDescription = "${channel.name} tone curve" }
        .padding(14.dp)
        .pointerInput(channel) {
            detectTapGestures { at ->
                val index = nearest(at, size.width, size.height, 15.dp.toPx())
                if (index >= 0) selected = index
                else if (latest.size < 16) {
                    val x = (255 * at.x / size.width).roundToInt().coerceIn(1,254)
                    val y = (255 - 255 * at.y / size.height).roundToInt().coerceIn(0,255)
                    val list = latest.filterNot { it.x == x } + TonePoint(x,y)
                    begin()
                    selected = list.count { it.x < x }
                    commit(channel, list.sortedBy { it.x })
                }
            }
        }.pointerInput(channel) {
            var drag = -1
            detectDragGestures(onDragStart = {
                drag = nearest(it, size.width, size.height, 30.dp.toPx())
                if (drag >= 0) { begin(); selected = drag }
            }) { event, _ ->
                val old = latest
                if (drag !in old.indices) return@detectDragGestures
                event.consume()
                val x = when (drag) {
                    0 -> 0
                    old.lastIndex -> 255
                    else -> (255 * event.position.x / size.width).roundToInt()
                        .coerceIn(old[drag-1].x+1, old[drag+1].x-1)
                }
                val y = (255 - 255 * event.position.y / size.height).roundToInt().coerceIn(0,255)
                commit(channel, old.toMutableList().also { it[drag] = TonePoint(x,y) })
            }
        }) {
        val grid = Color(0xFF374653)
        for (i in 0..4) {
            val x = size.width*i/4
            val y = size.height*i/4
            drawLine(grid, Offset(x,0f), Offset(x,size.height))
            drawLine(grid, Offset(0f,y), Offset(size.width,y))
        }
        drawLine(Color.Gray, Offset(0f,size.height), Offset(size.width,0f))
        val scale = androidx.compose.ui.graphics.Matrix().apply { this.scale(size.width/255f,size.height/255f) }
        val line = Path().apply { addPath(path); transform(scale) }
        drawPath(line, ink, style = Stroke(2.dp.toPx()))
        points.forEachIndexed { i, p ->
            val center = Offset(p.x*size.width/255f, (255-p.y)*size.height/255f)
            if (i == selected) drawCircle(ink.copy(alpha=.25f), 13.dp.toPx(), center)
            drawCircle(ink, 6.dp.toPx(), center)
            drawCircle(Color.Black, 3.dp.toPx(), center)
        }
    }
    Row(Modifier.horizontalScroll(rememberScrollState())) {
        TextButton(onClick = {
            begin()
            commit(channel, listOf(TonePoint(0,0), TonePoint(64,44), TonePoint(191,211), TonePoint(255,255)))
            selected = 1
        }) { Text("S-curve") }
        TextButton(enabled = selected in 1 until points.lastIndex, onClick = {
            begin()
            commit(channel, points.toMutableList().also { it.removeAt(selected) })
            selected = -1
        }) { Text("Delete point") }
        TextButton(enabled = channel in tones, onClick = {
            begin()
            commit(channel, identityTone)
            selected = -1
        }) { Text("Reset curve") }
    }
}
