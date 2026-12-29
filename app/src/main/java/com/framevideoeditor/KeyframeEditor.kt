package com.framevideoeditor

import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.ui.Modifier
import androidx.compose.material3.MaterialTheme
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
    var custom by remember(point) { mutableStateOf(point.easing as? KeyEasing.Custom ?: KeyEasing.Custom()) }
    var editingCurve by remember(point) { mutableStateOf(false) }
    val timeMs = time.toLongOrNull()?.takeIf { it >= 0 && it <= Long.MAX_VALUE - originMs }?.plus(originMs)
        ?.takeIf { it in allowedTime }
    val parsed = value.replace(',', '.').toFloatOrNull()?.takeIf { it.isFinite() && it in channel.range }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (editingCurve) "Custom easing" else "Edit ${channel.label} keyframe") },
        text = {
            if (editingCurve) {
                Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    CustomCurveEditor(custom) { custom = it; easing = it }
                    TextButton(onClick = { editingCurve = false }) { Text("Back to values") }
                }
            } else Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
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
                        FilterChip(easing is KeyEasing.Custom, {
                            easing = custom
                            editingCurve = true
                        }, label = { Text("Custom") })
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

@Composable
internal fun GraphPicker(
    group: String,
    groups: Map<String, List<EditChannel>>,
    active: EditChannel,
    onPick: (String, EditChannel) -> Unit
) {
    var open by remember { mutableStateOf(false) }
    Row(Modifier.fillMaxWidth(), verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
        Text("$group keyframes", style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
        TextButton(onClick = { open = true }) { Text("All properties") }
    }
    if (!open) return
    var search by remember { mutableStateOf("") }
    val query = search.trim()
    AlertDialog(
        onDismissRequest = { open = false },
        title = { Text("Keyframe property") },
        text = {
            Column {
                OutlinedTextField(search, { search = it }, label = { Text("Search tools and effects") },
                    singleLine = true, modifier = Modifier.fillMaxWidth())
                val matches = groups.mapValues { (category, channels) ->
                    channels.filter { category.contains(query, true) || it.label.contains(query, true) }
                }.filterValues { it.isNotEmpty() }
                if (matches.isEmpty()) Text("No matching properties", Modifier.padding(vertical = 16.dp))
                key(query) {
                    androidx.compose.foundation.lazy.LazyColumn(Modifier.heightIn(max = 360.dp)) {
                        matches.forEach { (category, channels) ->
                            item {
                                Text(category, color = MaterialTheme.colorScheme.primary,
                                    style = MaterialTheme.typography.labelLarge,
                                    modifier = Modifier.padding(top = 12.dp))
                            }
                            items(channels.size) { index ->
                                val channel = channels[index]
                                TextButton(onClick = {
                                    open = false
                                    onPick(category, channel)
                                }, modifier = Modifier.fillMaxWidth()) {
                                    Text(channel.label, modifier = Modifier.weight(1f),
                                        color = MaterialTheme.colorScheme.onSurface)
                                    if (channel == active) Text("Selected")
                                }
                            }
                        }
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = { open = false }) { Text("Close") } }
    )
}
