package com.framevideoeditor.domain

data class CaptionCue(val startMs: Long, val endMs: Long, val text: String) {
    init {
        require(startMs >= 0L)
        require(endMs >= startMs)
    }

    fun contains(positionMs: Long): Boolean = positionMs >= startMs && positionMs < endMs
}

fun activeCaptionAt(captions: List<CaptionCue>, positionMs: Long): CaptionCue? =
    captions.firstOrNull { it.contains(positionMs) }

enum class CanvasPreset(val label: String, val aspectRatio: Float) {
    PORTRAIT("9:16", 9f / 16f),
    LANDSCAPE("16:9", 16f / 9f),
    SQUARE("1:1", 1f),
    FOUR_FIVE("4:5", 4f / 5f),
    FOUR_THREE("4:3", 4f / 3f)
}

data class CanvasOutputSize(val width: Int, val height: Int)

fun canvasOutputSize(height: Int, aspectRatio: Float): CanvasOutputSize {
    require(height > 0)
    require(aspectRatio.isFinite() && aspectRatio > 0f)
    val evenHeight = height - height % 2
    val rawWidth = (evenHeight * aspectRatio).toInt().coerceAtLeast(2)
    return CanvasOutputSize(rawWidth - rawWidth % 2, evenHeight)
}
