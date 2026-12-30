package com.framevideoeditor

import android.graphics.Bitmap
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.view.PixelCopy
import android.view.SurfaceView
import androidx.compose.foundation.Canvas
import androidx.compose.material.icons.filled.Fullscreen
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlin.coroutines.resume
import kotlin.math.exp
import kotlin.math.roundToInt

private const val sampleColumns = 144
private const val sampleRows = 90
private val copyHandler by lazy { Handler(Looper.getMainLooper()) }

@Composable
internal fun ColorScopes(surface: SurfaceView?, modifier: Modifier = Modifier) {
    var mode by remember { mutableStateOf(ScopeMode.Waveform) }
    var frozen by remember { mutableStateOf(false) }
    var expanded by remember { mutableStateOf(false) }
    var intensity by remember { mutableFloatStateOf(1f) }
    var menu by remember { mutableStateOf(false) }
    var frame by remember(surface) { mutableStateOf<ScopeFrame?>(null) }
    LaunchedEffect(surface, frozen) {
        if (surface == null || frozen || Build.VERSION.SDK_INT < 24) return@LaunchedEffect
        while (true) {
            if (surface.holder.surface.isValid && surface.isShown) {
                readScopePixels(surface)?.let { pixels ->
                    frame = withContext(Dispatchers.Default) { analyzeScopeFrame(pixels, sampleColumns) }
                }
            }
            delay(160)
        }
    }
    val trace by produceState<ImageBitmap?>(null, frame, mode, intensity) {
        value = frame?.let { source -> withContext(Dispatchers.Default) { traceBitmap(source, mode, intensity) } }
    }

    @Composable
    fun panel(bounds: Modifier, large: Boolean) {
        Column(bounds.background(Color(0xFF10151C), RoundedCornerShape(9.dp)).padding(horizontal = 6.dp, vertical = 3.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.weight(1f)) {
                    TextButton(onClick = { menu = true },
                        contentPadding = PaddingValues(horizontal = 3.dp)) {
                        Text(mode.label, maxLines = 1, style = MaterialTheme.typography.labelMedium)
                        Icon(Icons.Default.ArrowDropDown, null, Modifier.size(16.dp))
                    }
                    DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                        ScopeMode.entries.forEach { item ->
                            DropdownMenuItem(text = { Text(item.label) }, onClick = { mode = item; menu = false })
                        }
                    }
                }
                if (!large) IconButton(onClick = { expanded = true }, modifier = Modifier.size(36.dp)) {
                    Icon(Icons.Default.Fullscreen, "Expand scopes", Modifier.size(22.dp))
                }
                IconButton(onClick = { frozen = !frozen }, enabled = frame != null, modifier = Modifier.size(32.dp)) {
                    Icon(if (frozen) Icons.Default.PlayArrow else Icons.Default.Pause,
                        if (frozen) "Resume scope" else "Freeze scope", Modifier.size(17.dp))
                }
            }
            Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                ScopeChart(mode, frame, trace)
                if (frame == null) Text(
                    if (Build.VERSION.SDK_INT < 24) "Scopes require Android 7.0" else "Waiting for video",
                    style = MaterialTheme.typography.labelSmall
                )
            }
            frame?.let {
                val black = (100f * it.nearBlack / it.total).roundToInt()
                val white = (100f * it.nearWhite / it.total).roundToInt()
                Text("Near black $black% · white $white%", fontSize = if (large) 14.sp else 10.sp,
                    color = Color(0xFFBDCAD6), maxLines = 1)
            }
            if (large) {
                if (mode != ScopeMode.Histogram) {
                    Text("Trace intensity ${(intensity * 100).roundToInt()}%", Modifier.padding(top = 12.dp))
                    Slider(value = intensity, onValueChange = { intensity = it }, valueRange = .25f..3f)
                }
                TextButton(onClick = { expanded = false }, modifier = Modifier.align(Alignment.End)) { Text("Done") }
            }
        }
    }
    if (expanded) {
        Dialog(onDismissRequest = { expanded = false }, properties = DialogProperties(usePlatformDefaultWidth = false)) {
            panel(Modifier.fillMaxSize().systemBarsPadding().padding(10.dp), true)
        }
        Spacer(modifier)
    } else panel(modifier, false)
}

@androidx.annotation.RequiresApi(24)
private suspend fun readScopePixels(surface: SurfaceView): IntArray? = suspendCancellableCoroutine { continuation ->
    val bitmap = Bitmap.createBitmap(sampleColumns, sampleRows, Bitmap.Config.ARGB_8888)
    try {
        PixelCopy.request(surface, bitmap, { result ->
            try {
                val pixels = if (result == PixelCopy.SUCCESS && continuation.isActive) {
                    IntArray(sampleColumns * sampleRows).also {
                        bitmap.getPixels(it, 0, sampleColumns, 0, 0, sampleColumns, sampleRows)
                    }
                } else null
                continuation.resume(pixels)
            } finally {
                bitmap.recycle()
            }
        }, copyHandler)
    } catch (_: IllegalArgumentException) {
        bitmap.recycle()
        continuation.resume(null)
    }
}

private fun traceBitmap(frame: ScopeFrame, mode: ScopeMode, intensity: Float): ImageBitmap? {
    if (mode == ScopeMode.Histogram) return null
    fun alpha(hits: Int) = ((1.0 - exp(-0.4 * intensity * hits)) * 255).roundToInt()
    if (mode == ScopeMode.Vector) {
        val pixels = IntArray(frame.chroma.size) { i ->
            (alpha(frame.chroma[i]) shl 24) or 0x8DFFD8
        }
        return Bitmap.createBitmap(pixels, SCOPE_LEVELS, SCOPE_LEVELS, Bitmap.Config.ARGB_8888).asImageBitmap()
    }
    val colors = if (mode == ScopeMode.Parade) intArrayOf(0xFF666E, 0x56EE8A, 0x71AFFF) else intArrayOf(0x56EE8A)
    val width = frame.columns * colors.size
    val pixels = IntArray(width * SCOPE_LEVELS)
    colors.forEachIndexed { lane, color ->
        val counts = frame.traces[if (mode == ScopeMode.Parade) lane + 1 else 0]
        for (column in 0 until frame.columns) {
            for (level in 0 until SCOPE_LEVELS) {
                val hits = counts[column * SCOPE_LEVELS + level]
                if (hits == 0) continue
                val alpha = alpha(hits)
                val row = SCOPE_LEVELS - level - 1
                pixels[row * width + lane * frame.columns + column] = (alpha shl 24) or color
            }
        }
    }
    return Bitmap.createBitmap(pixels, width, SCOPE_LEVELS, Bitmap.Config.ARGB_8888).asImageBitmap()
}

@Composable
private fun ScopeChart(mode: ScopeMode, frame: ScopeFrame?, trace: ImageBitmap?) {
    val measurer = rememberTextMeasurer()
    val textStyle = MaterialTheme.typography.labelSmall.copy(color = Color(0xFFABB9C8), fontSize = 9.sp)
    val histMode = mode == ScopeMode.Histogram
    val grid = Color(0xFF516477)
    if (mode == ScopeMode.Vector) {
        Canvas(Modifier.fillMaxSize().semantics { contentDescription = "Vectorscope, Rec.709 chroma" }) {
            val side = size.minDimension - 26.dp.toPx()
            if (side < 2) return@Canvas
            val r = side / 2
            for (i in 1..4) drawCircle(grid.copy(alpha = .65f), r * i / 4, style = Stroke(1.dp.toPx()))
            drawLine(grid, center - Offset(r,0f), center + Offset(r,0f))
            drawLine(grid, center - Offset(0f,r), center + Offset(0f,r))
            trace?.let { drawImage(it, dstOffset = IntOffset((center.x-r).roundToInt(), (center.y-r).roundToInt()),
                dstSize = IntSize(side.roundToInt(), side.roundToInt())) }
            val colors = listOf(Color.Red, Color.Yellow, Color.Green, Color.Cyan, Color.Blue, Color.Magenta)
            colors.forEachIndexed { i, color ->
                val index = chromaIndex((color.red*255).roundToInt(), (color.green*255).roundToInt(), (color.blue*255).roundToInt())
                val vector = Offset(index % SCOPE_LEVELS - 50f, index / SCOPE_LEVELS - 50f) * (r / 50)
                drawCircle(color, 3.dp.toPx(), center + vector * .75f, style = Stroke(1.dp.toPx()))
                val label = measurer.measure("RYGCBM"[i].toString(), textStyle.copy(color = color))
                drawText(label, topLeft = center + vector - Offset(label.size.width / 2f, label.size.height / 2f))
            }
        }
        return
    }
    Canvas(Modifier.fillMaxSize().semantics { contentDescription = "${mode.label}, 0 to 100 IRE" }) {
        val left = if (histMode) 9.dp.toPx() else 25.dp.toPx()
        val top = 12.dp.toPx()
        val bottom = size.height - 14.dp.toPx()
        val right = size.width - 7.dp.toPx()
        val width = right - left
        val height = bottom - top
        if (width < 1 || height < 1) return@Canvas
        drawRect(Color(0xFF080E14), Offset(left, top), Size(width, height))
        if (histMode) {
            val histogram = frame?.histogram
            val peak = histogram?.maxOrNull()?.coerceAtLeast(1) ?: 1
            if (histogram != null) {
                val step = width / SCOPE_LEVELS
                histogram.forEachIndexed { level, count ->
                    val bar = count.toFloat() / peak * height
                    drawRect(Color(0xFF56EE8A), Offset(left + level * step, bottom - bar), Size(step, bar))
                }
            }
        } else if (trace != null) {
            drawImage(trace, dstOffset = IntOffset(left.roundToInt(), top.roundToInt()),
                dstSize = IntSize(width.roundToInt(), height.roundToInt()))
        }
        if (!histMode) {
            for (i in 1..9) {
                val y = bottom - i * height / 10
                drawLine(grid.copy(alpha = .32f), Offset(left, y), Offset(right, y))
            }
        }
        for (level in 0..100 step (if (!histMode && height > 260.dp.toPx()) 10 else 25)) {
            val fraction = level / 100f
            if (histMode) {
                val x = left + fraction * width
                drawLine(grid, Offset(x, top), Offset(x, bottom))
                val label = measurer.measure(level.toString(), textStyle)
                drawText(label, topLeft = Offset((x - label.size.width / 2f).coerceIn(0f, (size.width - label.size.width).coerceAtLeast(0f)), bottom))
            } else {
                val y = bottom - fraction * height
                drawLine(if (level == 0 || level == 100) Color(0xFFE5AC67) else grid.copy(alpha = .65f), Offset(left, y), Offset(right, y))
                val label = measurer.measure(level.toString(), textStyle)
                drawText(label, topLeft = Offset(left - label.size.width - 3.dp.toPx(), (y - label.size.height / 2f).coerceAtLeast(0f)))
            }
        }
        if (mode == ScopeMode.Parade) {
            for (lane in 1..2) {
                val x = left + width * lane / 3
                drawLine(grid, Offset(x, top), Offset(x, bottom))
            }
        }
        drawText(measurer.measure("IRE", textStyle), topLeft = Offset(left, 0f))
    }
}
