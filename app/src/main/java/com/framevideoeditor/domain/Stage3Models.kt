package com.framevideoeditor.domain

data class ClipTransform(
    val x: Float = 0f,
    val y: Float = 0f,
    val scaleX: Float = 1f,
    val scaleY: Float = 1f,
    val rotationDegrees: Float = 0f,
    val opacity: Float = 1f,
    val flipHorizontal: Boolean = false,
    val flipVertical: Boolean = false
)

data class SpeedCurve(val points: List<SpeedPoint> = listOf(SpeedPoint(0f, 1f), SpeedPoint(1f, 1f))) {
    fun speedAt(progress: Float): Float {
        val sorted = points.sortedBy { it.progress }
        val right = sorted.indexOfFirst { it.progress >= progress }.coerceAtLeast(1)
        val left = sorted[right - 1]
        val next = sorted.getOrElse(right) { left }
        val t = ((progress - left.progress) / (next.progress - left.progress).coerceAtLeast(0.001f)).coerceIn(0f, 1f)
        return left.speed + (next.speed - left.speed) * t
    }
}
data class SpeedPoint(val progress: Float, val speed: Float)

enum class MaskShape { NONE, LINEAR, MIRROR, CIRCLE, RECTANGLE, HEART, STAR }
data class MaskSettings(val shape: MaskShape = MaskShape.NONE, val feather: Float = 0f, val inverted: Boolean = false, val rotation: Float = 0f)

data class NullGroupTargets(
    val video: Boolean = false,
    val text: Boolean = false,
    val stickerIndices: Set<Int> = emptySet()
) {
    fun toggleSticker(index: Int) = copy(stickerIndices = if (index in stickerIndices) stickerIndices - index else stickerIndices + index)
    fun removeSticker(index: Int) = copy(stickerIndices = stickerIndices.filter { it != index }.map { if (it > index) it - 1 else it }.toSet())
}

fun perspectiveDepthScale(z: Float): Float = Math.pow(2.0, z.coerceIn(-2f, 2f).toDouble()).toFloat().coerceIn(0.25f, 4f)

data class AudioSettings(val volume: Float = 1f, val fadeInMs: Long = 0, val fadeOutMs: Long = 0, val muted: Boolean = false)
