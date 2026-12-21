package com.framevideoeditor.domain

data class ClipLayout(val clipId: String, val range: TimelineRange)

fun rippleDelete(layout: List<ClipLayout>, clipId: String): List<ClipLayout> {
    val removed = layout.firstOrNull { it.clipId == clipId } ?: return layout
    val shift = removed.range.durationMs
    return layout.filterNot { it.clipId == clipId }.map {
        val start = if (it.range.startMs > removed.range.startMs) it.range.startMs - shift else it.range.startMs
        it.copy(range = TimelineRange(start, start + it.range.durationMs))
    }
}

fun reorderLayouts(layout: List<ClipLayout>, from: Int, to: Int): List<ClipLayout> {
    if (from !in layout.indices || to !in layout.indices) return layout
    val result = layout.toMutableList()
    result.add(to.coerceIn(result.indices), result.removeAt(from))
    var cursor = 0L
    return result.map { item ->
        val next = item.copy(range = TimelineRange(cursor, cursor + item.range.durationMs))
        cursor = next.range.endMs
        next
    }
}

fun playheadFromPixel(viewport: TimelineViewport, pixel: Float, durationMs: Long, snapPoints: List<SnapPoint>): Long {
    val raw = viewport.timeAt(pixel).coerceIn(0, durationMs)
    return nearestSnap(raw, snapPoints, (1000f / viewport.pixelsPerSecond * 10f).toLong())?.timeMs ?: raw
}

fun trimHandleFromPixel(viewport: TimelineViewport, pixel: Float, range: TimelineRange, durationMs: Long, startHandle: Boolean): TimelineRange {
    val time = viewport.timeAt(pixel).coerceIn(0, durationMs)
    return if (startHandle) range.withStart(time, durationMs) else range.withEnd(time, durationMs)
}