package com.framevideoeditor.domain

data class TimelineRange(val startMs: Long, val endMs: Long) {
    val durationMs: Long get() = (endMs - startMs).coerceAtLeast(0)
    fun isValid(sourceDurationMs: Long) = startMs >= 0 && endMs > startMs && endMs <= sourceDurationMs
    fun withStart(value: Long, sourceDurationMs: Long) = copy(startMs = value.coerceIn(0, (endMs - 1).coerceAtLeast(0))).normalized(sourceDurationMs)
    fun withEnd(value: Long, sourceDurationMs: Long) = copy(endMs = value.coerceIn(startMs + 1, sourceDurationMs)).normalized(sourceDurationMs)
    private fun normalized(sourceDurationMs: Long) = copy(startMs = startMs.coerceIn(0, sourceDurationMs), endMs = endMs.coerceIn(startMs + 1, sourceDurationMs))
}

data class SnapPoint(val timeMs: Long, val label: String)
fun nearestSnap(timeMs: Long, points: List<SnapPoint>, thresholdMs: Long): SnapPoint? =
    points.minByOrNull { kotlin.math.abs(it.timeMs - timeMs) }?.takeIf { kotlin.math.abs(it.timeMs - timeMs) <= thresholdMs }

data class TimelineViewport(val durationMs: Long, val pixelsPerSecond: Float = 80f, val scrollMs: Long = 0) {
    fun timeAt(pixel: Float) = scrollMs + (pixel / pixelsPerSecond * 1000f).toLong()
    fun pixelAt(timeMs: Long) = ((timeMs - scrollMs) / 1000f * pixelsPerSecond)
    fun zoom(factor: Float) = copy(pixelsPerSecond = (pixelsPerSecond * factor).coerceIn(24f, 480f))
}
