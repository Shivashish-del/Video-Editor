package com.framevideoeditor

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import java.util.Locale
import java.util.UUID
import kotlin.math.roundToLong

internal data class CaptionCue(val id: String, val text: String, val startMs: Long, val endMs: Long, val automatic: Boolean = false)

internal fun List<CaptionCue>.visibleIn(startMs: Long, endMs: Long): List<CaptionCue> =
    filter { it.startMs < endMs && it.endMs > startMs }.sortedBy { it.startMs }

@Composable
internal fun CaptionPanel(
    cues: List<CaptionCue>,
    startMs: Long,
    endMs: Long,
    playheadMs: Long,
    addRequested: Boolean,
    onAddHandled: () -> Unit,
    onSeek: (Long) -> Unit,
    onSave: (CaptionCue) -> Unit,
    onDelete: (CaptionCue) -> Unit
) {
    var editing by remember { mutableStateOf<CaptionCue?>(null) }
    LaunchedEffect(addRequested) {
        if (addRequested) {
            if (endMs > startMs) {
                val start = playheadMs.coerceIn(startMs, endMs - 1)
                editing = CaptionCue(UUID.randomUUID().toString(), "", start, (start + 2_000).coerceAtMost(endMs))
            }
            onAddHandled()
        }
    }
    val visible = remember(cues, startMs, endMs) { cues.visibleIn(startMs, endMs) }
    val pageSize = 12
    val lastPage = (visible.size - 1).coerceAtLeast(0) / pageSize
    var page by remember(startMs, endMs) { mutableIntStateOf(0) }
    val visiblePage = page.coerceIn(0, lastPage)
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text("Clip captions", style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
        Text("${visible.size}", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary)
    }
    if (lastPage > 0) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
            TextButton(enabled = visiblePage > 0, onClick = { page = visiblePage - 1 }) { Text("Previous") }
            Text("Page ${visiblePage + 1} of ${lastPage + 1}", style = MaterialTheme.typography.labelSmall)
            TextButton(enabled = visiblePage < lastPage, onClick = { page = visiblePage + 1 }) { Text("Next") }
        }
    }
    visible.drop(visiblePage * pageSize).take(pageSize).forEach { cue ->
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            TextButton(onClick = { onSeek(cue.startMs.coerceAtLeast(startMs)) }, modifier = Modifier.weight(1f)) {
                Column(Modifier.fillMaxWidth()) {
                    Text(cue.text, maxLines = 2)
                    Text("${seconds((cue.startMs - startMs).coerceAtLeast(0))}–${seconds((cue.endMs - startMs).coerceAtMost(endMs - startMs))} s",
                        style = MaterialTheme.typography.labelSmall)
                }
            }
            IconButton(onClick = { editing = cue }) { Icon(Icons.Default.Edit, "Edit caption") }
            IconButton(onClick = { onDelete(cue) }) { Icon(Icons.Default.Delete, "Delete caption") }
        }
    }
    editing?.let { cue ->
        key(cue.id) {
            var text by remember { mutableStateOf(cue.text) }
            var start by remember { mutableStateOf(seconds((cue.startMs - startMs).coerceAtLeast(0))) }
            var end by remember { mutableStateOf(seconds((cue.endMs - startMs).coerceAtMost(endMs - startMs))) }
            val from = parseMillis(start)
            val to = parseMillis(end)
            val valid = from != null && to != null && from in 0 until to && to <= endMs - startMs
            val overlaps = valid && cues.any { it.id != cue.id && it.startMs < startMs + to!! && it.endMs > startMs + from!! }
            AlertDialog(
                onDismissRequest = { editing = null },
                title = { Text(if (cue.text.isEmpty()) "Add caption" else "Edit caption") },
                text = {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedTextField(text, { if (it.length <= 120) text = it }, label = { Text("Caption text") }, maxLines = 3)
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            OutlinedTextField(start, { start = it }, Modifier.weight(1f), label = { Text("Start (s)") },
                                singleLine = true, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal))
                            OutlinedTextField(end, { end = it }, Modifier.weight(1f), label = { Text("End (s)") },
                                singleLine = true, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal))
                        }
                        val error = when {
                            !valid -> "Choose a range inside the ${seconds(endMs - startMs)} s clip."
                            overlaps -> "This range overlaps another caption."
                            else -> null
                        }
                        error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
                    }
                },
                confirmButton = {
                    TextButton(enabled = valid && !overlaps && text.isNotBlank(), onClick = {
                        onSave(cue.copy(automatic = false, text = text.trim(), startMs = startMs + requireNotNull(from), endMs = startMs + requireNotNull(to)))
                        editing = null
                    }) { Text("Save") }
                },
                dismissButton = { TextButton(onClick = { editing = null }) { Text("Cancel") } }
            )
        }
    }
}

private fun seconds(ms: Long) = String.format(Locale.ROOT, "%.3f", ms / 1000.0).trimEnd('0').trimEnd('.')

private fun parseMillis(text: String): Long? =
    text.trim().replace(',', '.').toDoubleOrNull()
        ?.takeIf { it.isFinite() && it >= 0 && it < Long.MAX_VALUE / 1000.0 }
        ?.let { (it * 1000.0).roundToLong() }
