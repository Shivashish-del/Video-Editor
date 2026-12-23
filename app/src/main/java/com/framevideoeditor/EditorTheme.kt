package com.framevideoeditor

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

@Composable
fun EditorTheme(content: @Composable () -> Unit) {
    MaterialTheme(colorScheme = darkColorScheme(
        primary = Color(0xFF35D8E4), onPrimary = Color(0xFF002F33),
        secondary = Color(0xFF35D8E4), background = Color(0xFF090B10),
        surface = Color(0xFF141820), surfaceVariant = Color(0xFF202630),
        onSurface = Color(0xFFF5F7FA), onSurfaceVariant = Color(0xFFA4ADBC)
    ), content = content)
}
