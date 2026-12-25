package com.framevideoeditor

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Block
import androidx.compose.material.icons.filled.FormatColorFill
import androidx.compose.material.icons.filled.Gradient
import androidx.compose.material.icons.filled.Image
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import kotlin.math.roundToInt

@Composable
internal fun ColorFillPanel(fill: LayerFill, hasOriginalImage: Boolean, onChange: (LayerFill) -> Unit, onPick: () -> Unit) {
    Text("Color & Fill", style = MaterialTheme.typography.titleMedium)
    ControlTiles(FillMode.entries.map { mode ->
        val icon = when (mode) {
            FillMode.None -> Icons.Default.Block
            FillMode.Solid -> Icons.Default.FormatColorFill
            FillMode.Gradient -> Icons.Default.Gradient
            FillMode.Image -> Icons.Default.Image
        }
        ControlTile(mode.label, icon, selected = fill.mode == mode) {
            onChange(fill.copy(mode = mode))
        }
    }, compact = true)
    when (fill.mode) {
        FillMode.None -> Unit
        FillMode.Solid -> FillColorButton("Color", fill.color) { onChange(fill.copy(color = it)) }
        FillMode.Gradient -> {
            Row(horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                FillColorButton("Start", fill.color) { onChange(fill.copy(color = it)) }
                FillColorButton("End", fill.gradientEnd) { onChange(fill.copy(gradientEnd = it)) }
                TextButton(onClick = { onChange(fill.copy(color = fill.gradientEnd, gradientEnd = fill.color)) }) { Text("Swap") }
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("Angle", Modifier.weight(1f))
                Text("${fill.angle.roundToInt()}°")
            }
            var angle by remember(fill.angle) { mutableFloatStateOf(fill.angle) }
            ThinEditorSlider(label = "Gradient angle", value = angle, range = 0f..360f,
                onChange = { angle = it }, onFinished = { onChange(fill.copy(angle = angle)) })
        }
        FillMode.Image -> {
            OutlinedButton(onClick = onPick) {
                Text(if (fill.imageUri != null || hasOriginalImage) "Replace image" else "Choose image")
            }
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                ImageFillFit.entries.forEach { mode ->
                    FilterChip(fill.imageFit == mode, onClick = { onChange(fill.copy(imageFit = mode)) },
                        label = { Text(mode.label) })
                }
            }
        }
    }
}

@Composable
private fun FillColorButton(label: String, initial: Int, onColor: (Int) -> Unit) {
    var editing by remember { mutableStateOf(false) }
    OutlinedButton(onClick = { editing = true }) {
        Box(Modifier.size(14.dp).background(Color(initial), CircleShape))
        Spacer(Modifier.width(5.dp))
        Text(label)
    }
    if (!editing) return
    var hex by remember { mutableStateOf("%08X".format(initial)) }
    val parsed = hex.trim().removePrefix("#").let { value ->
        when (value.length) {
            6 -> value.toLongOrNull(16)?.let { (0xFF000000L or it).toInt() }
            8 -> value.toLongOrNull(16)?.toInt()
            else -> null
        }
    }
    AlertDialog(onDismissRequest = { editing = false }, title = { Text(label) }, text = {
        Column {
            Row {
                listOf("White" to -1, "Cyan" to 0xFF35D8E6.toInt(), "Yellow" to 0xFFFFD55C.toInt(),
                    "Pink" to 0xFFFF659A.toInt(), "Black" to 0xFF151820.toInt()).forEach { (name, color) ->
                    IconButton(onClick = { hex = "%08X".format(color) }) {
                        Icon(Icons.Default.FormatColorFill, name, tint = Color(color))
                    }
                }
            }
            OutlinedTextField(hex, { hex = it }, label = { Text("Hex color") }, singleLine = true)
        }
    }, confirmButton = {
        TextButton(enabled = parsed != null, onClick = {
            if (parsed != null) onColor(parsed)
            editing = false
        }) { Text("Apply") }
    }, dismissButton = { TextButton(onClick = { editing = false }) { Text("Cancel") } })
}
