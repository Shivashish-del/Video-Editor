package com.framevideoeditor

internal enum class CanvasRatio(val label: String, val aspect: Float?) {
    Source("Source", null),
    Portrait("9:16", 9f / 16f),
    Landscape("16:9", 16f / 9f),
    Square("1:1", 1f),
    Social("4:5", 4f / 5f),
    Classic("4:3", 4f / 3f),
    Wide("21:9", 21f / 9f)
}
