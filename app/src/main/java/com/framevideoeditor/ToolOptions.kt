package com.framevideoeditor

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.runtime.key
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.unit.dp

internal data class EditorTool(
    val label: String,
    val icon: ImageVector,
    val selected: Boolean = false,
    val onClick: () -> Unit
)

@Composable
internal fun EditorToolbar(group: String, tools: List<EditorTool>, onBack: (() -> Unit)?) {
    val mainScroll = rememberScrollState()
    Row(
        Modifier.fillMaxWidth().navigationBarsPadding().padding(horizontal = 4.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        if (onBack != null) IconButton(onClick = onBack) {
            Icon(Icons.AutoMirrored.Filled.ArrowBack, "All editing tools")
        }
        key(group) {
            val scroll = if (onBack == null) mainScroll else rememberScrollState()
            val compactMain = group == "Media" && tools.size > 1
            val row = Modifier.weight(1f)
            Row(
                (if (compactMain) row else row.horizontalScroll(scroll)).padding(horizontal = 4.dp, vertical = 4.dp),
                horizontalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                tools.forEach { tool ->
                    val colors = MaterialTheme.colorScheme
                    Surface(
                        onClick = tool.onClick,
                        modifier = if (compactMain) Modifier.weight(1f) else Modifier,
                        color = if (tool.selected) colors.primary.copy(alpha = 0.14f) else colors.surface,
                        contentColor = if (tool.selected) colors.primary else colors.onSurface,
                        shape = RoundedCornerShape(10.dp)
                    ) {
                        Column(
                            if (compactMain) Modifier.fillMaxWidth().padding(vertical = 8.dp)
                            else Modifier.widthIn(min = 60.dp).padding(horizontal = 10.dp, vertical = 8.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            if (group == "Keyframes") KeyframeRhombus(LocalContentColor.current, description = null)
                            else Icon(tool.icon, null, modifier = Modifier.size(20.dp))
                            Text(tool.label, style = MaterialTheme.typography.labelSmall, maxLines = 1)
                        }
                    }
                }
            }
        }
    }
}
