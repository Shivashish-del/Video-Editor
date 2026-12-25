package com.framevideoeditor

import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp

@Composable
internal fun BlendModeOptions(mode: LayerBlend, onMode: (LayerBlend) -> Unit) {
    var expanded by remember(mode.group) { mutableStateOf(mode.group) }
    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
        TextButton(onClick = { onMode(LayerBlend.Normal); expanded = null }, modifier = Modifier.fillMaxWidth()) {
            Text("Normal", Modifier.weight(1f))
            if (mode == LayerBlend.Normal) Icon(Icons.Default.Check, "Selected")
        }
        BlendGroup.entries.forEach { group ->
            TextButton(onClick = { expanded = group.takeUnless { it == expanded } }, modifier = Modifier.fillMaxWidth()) {
                Text(group.label, Modifier.weight(1f))
                if (mode.group == group) Text(mode.label, Modifier.padding(end = 8.dp), color = MaterialTheme.colorScheme.primary)
                Icon(if (expanded == group) Icons.Default.ExpandLess else Icons.Default.ExpandMore,
                    if (expanded == group) "Collapse ${group.label}" else "Expand ${group.label}")
            }
            if (expanded == group) {
                LayerBlend.entries.filter { it.group == group }.forEach { item ->
                    TextButton(onClick = { onMode(item) }, modifier = Modifier.fillMaxWidth().padding(start = 20.dp)) {
                        Text(item.label, Modifier.weight(1f))
                        if (item == mode) Icon(Icons.Default.Check, "Selected")
                    }
                }
            }
        }
    }
}
