package com.framevideoeditor

import android.content.Context
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import org.json.JSONObject
import java.util.Locale

@Composable
internal fun CustomCurveEditor(curve: KeyEasing.Custom, onChange: (KeyEasing.Custom) -> Unit) {
    val colors = MaterialTheme.colorScheme
    val current by rememberUpdatedState(curve)
    val update by rememberUpdatedState(onChange)
    val context = LocalContext.current
    val prefs = remember(context) { context.getSharedPreferences("keyframe_curves", Context.MODE_PRIVATE) }
    var presets by remember {
        mutableStateOf(prefs.all.mapNotNull { (name, encoded) ->
            val saved = runCatching { JSONObject(encoded as String).readEasing() }.getOrNull()
            if (saved is KeyEasing.Custom) name to saved else null
        }.toMap())
    }
    var naming by remember { mutableStateOf(false) }
    var name by remember { mutableStateOf("") }
    var deleting by remember { mutableStateOf<String?>(null) }
    Text("Drag the two handles to shape the motion.", style = MaterialTheme.typography.bodySmall)
    Canvas(Modifier.fillMaxWidth().height(196.dp)
        .background(colors.surfaceVariant, RoundedCornerShape(12.dp))
        .semantics { contentDescription = "Custom easing graph" }
        .padding(16.dp)
        .pointerInput(Unit) {
            var first = true
            detectDragGestures(onDragStart = { touch ->
                fun distance(x: Float, y: Float) =
                    (touch - Offset(x * size.width, (1 - y) * size.height)).getDistanceSquared()
                val a = distance(current.x1, current.y1)
                val b = distance(current.x2, current.y2)
                first = if (a == b) touch.x < size.width / 2f else a < b
            }) { change, _ ->
                change.consume()
                val x = (change.position.x / size.width.coerceAtLeast(1)).coerceIn(0f, 1f)
                val y = (1f - change.position.y / size.height.coerceAtLeast(1)).coerceIn(0f, 1f)
                update(if (first) current.copy(x1 = x, y1 = y) else current.copy(x2 = x, y2 = y))
            }
        }) {
        fun point(x: Float, y: Float) = Offset(x * size.width, (1 - y) * size.height)
        for (i in 0..4) {
            val t = i / 4f
            drawLine(colors.outlineVariant, point(t, 0f), point(t, 1f))
            drawLine(colors.outlineVariant, point(0f, t), point(1f, t))
        }
        val start = point(0f, 0f)
        val end = point(1f, 1f)
        val a = point(curve.x1, curve.y1)
        val b = point(curve.x2, curve.y2)
        drawLine(colors.outline, start, end, 1.dp.toPx())
        drawLine(colors.onSurfaceVariant, start, a, 1.5.dp.toPx())
        drawLine(colors.onSurfaceVariant, end, b, 1.5.dp.toPx())
        val path = Path().apply {
            moveTo(start.x, start.y)
            cubicTo(a.x, a.y, b.x, b.y, end.x, end.y)
        }
        drawPath(path, colors.primary, style = Stroke(3.dp.toPx()))
        for (handle in listOf(a, b)) {
            drawCircle(colors.primary, 9.dp.toPx(), handle)
            drawCircle(colors.surface, 5.dp.toPx(), handle)
        }
    }
    Text(String.format(Locale.ROOT, "A  %.2f, %.2f     B  %.2f, %.2f", curve.x1, curve.y1, curve.x2, curve.y2),
        style = MaterialTheme.typography.labelMedium)
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
        TextButton(onClick = { onChange(KeyEasing.Custom()) }) { Text("Reset") }
        TextButton(onClick = { name = ""; naming = true }) { Text("Save preset") }
    }
    if (presets.isNotEmpty()) {
        Row(Modifier.horizontalScroll(rememberScrollState()), verticalAlignment = Alignment.CenterVertically) {
            presets.toSortedMap().forEach { (label, saved) ->
                FilterChip(curve == saved, { onChange(saved) }, label = { Text(label) })
                TextButton(onClick = { deleting = label }) { Text("Delete") }
            }
        }
    }
    if (naming) {
        val label = name.trim()
        AlertDialog(onDismissRequest = { naming = false }, title = { Text("Save curve preset") },
            text = { OutlinedTextField(name, { name = it.take(32) }, singleLine = true,
                label = { Text("Preset name") }) },
            confirmButton = {
                TextButton(enabled = label.isNotBlank(), onClick = {
                    prefs.edit().putString(label, JSONObject().withEasing(curve).toString()).apply()
                    presets = presets + (label to curve)
                    naming = false
                }) { Text(if (label in presets) "Replace" else "Save") }
            },
            dismissButton = { TextButton(onClick = { naming = false }) { Text("Cancel") } })
    }
    deleting?.let { label ->
        AlertDialog(onDismissRequest = { deleting = null }, title = { Text("Delete “$label”?") },
            text = { Text("Your existing keyframes will keep their curves.") },
            confirmButton = { TextButton(onClick = {
                prefs.edit().remove(label).apply()
                presets = presets - label
                deleting = null
            }) { Text("Delete") } },
            dismissButton = { TextButton(onClick = { deleting = null }) { Text("Cancel") } })
    }
}
