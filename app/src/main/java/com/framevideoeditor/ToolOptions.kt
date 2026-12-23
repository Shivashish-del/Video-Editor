package com.framevideoeditor

import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp

private val options = mapOf(
    "Edit" to listOf("Split", "Trim", "Speed", "Volume", "Animations", "Delete", "Freeze", "Reverse", "Rotate", "Mirror", "Crop", "Replace", "Duplicate", "Mask", "Chroma key", "Stabilize", "Opacity", "Blend", "Beautify", "Cutout", "Voice changer", "Noise reduction"),
    "Audio" to listOf("Sounds library", "Extracted audio", "Voiceover", "Sound effects", "Fade in", "Fade out", "Beat detection", "Volume", "Speed"),
    "Text" to listOf("Add text", "Auto captions", "Text to speech", "Lyrics", "Stickers", "Fonts", "Styles", "Colors", "Stroke", "Shadow", "Background", "Spacing", "Alignment", "Text animations", "Templates"),
    "Overlay" to listOf("Add image", "Image layers"),
    "Filters" to listOf("Color filters", "Blur", "Vignette"),
    "Effects" to listOf("Blur", "Vignette", "Glow", "Shadow", "RGB split", "Mosaic"),
    "Canvas" to listOf("Color", "Blur", "Image canvas"),
    "Background" to listOf("Color", "Blur", "Image canvas"),
    "Transitions" to listOf("Cut", "Fade", "Slide"),
    "Voiceover" to listOf("Record", "Import audio"),
    "Motion" to listOf("Keyframes", "Blend modes", "Blur", "Glow", "Shadow", "Vignette", "Glitch", "RGB split", "Mosaic", "Speed ramps", "Effect packs")
)

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun ColumnScope.ToolOptions(tool: String, actions: Map<String, () -> Unit>) {
    val labels = options[tool] ?: return
    Text(tool, style = MaterialTheme.typography.titleMedium)
    FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        labels.forEach { label ->
            val action = actions[label]
            SuggestionChip(
                onClick = { action?.invoke() },
                enabled = action != null,
                label = { Text(label) }
            )
        }
    }
    if (labels.any { it !in actions }) {
        Text("Dimmed tools are unavailable.", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}
