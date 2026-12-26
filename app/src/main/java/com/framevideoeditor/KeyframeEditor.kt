package com.framevideoeditor

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.FilterChip
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.*
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import kotlin.math.round

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun KeyframeEditor(
    channel: EditChannel, point: EditKeyframe, originMs: Long, allowedTime: LongRange,
    onDismiss: () -> Unit, onSave: (EditKeyframe) -> Unit
) {
    var time by remember(point) { mutableStateOf((point.timeMs - originMs).toString()) }
    var value by remember(point) { mutableStateOf(point.value.toString()) }
    var easing by remember(point) { mutableStateOf(point.easing) }
    val timeMs = time.toLongOrNull()?.takeIf { it >= 0 && it <= Long.MAX_VALUE - originMs }?.plus(originMs)
        ?.takeIf { it in allowedTime }
    val parsed = value.replace(',', '.').toFloatOrNull()?.takeIf { it.isFinite() && it in channel.range }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Edit ${channel.label} keyframe") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(time, { time = it }, singleLine = true, isError = timeMs == null,
                    label = { Text("Layer time (ms)") }, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number))
                OutlinedTextField(value, { value = it }, singleLine = true, isError = parsed == null,
                    label = { Text("Value (${channel.range.start} to ${channel.range.endInclusive})") })
                if (!channel.stepped) {
                    Text("Easing to next keyframe")
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        KeyEasing.entries.forEach { option ->
                            FilterChip(easing == option, { easing = option }, label = { Text(option.label) })
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(enabled = timeMs != null && parsed != null, onClick = {
                if (timeMs != null && parsed != null) onSave(EditKeyframe(timeMs, if (channel.stepped) round(parsed) else parsed, easing))
            }) { Text("Save keyframe") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } }
    )
}
