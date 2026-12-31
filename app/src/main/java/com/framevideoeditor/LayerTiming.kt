package com.framevideoeditor

internal fun EditCurves.shiftedBy(delta: Long): EditCurves = mapValues { (_, points) ->
    points.map { it.copy(timeMs = it.timeMs + delta) }
}

internal data class OverlaySegment(val layer: VideoOverlayLayer, val keys: EditCurves)

internal fun Clip.segments(): List<OverlaySegment> = (otherOverlays + listOfNotNull(
    videoOverlay?.let { OverlaySegment(it, curves.filterKeys { ch -> ch.overlay }) }
)).sortedBy { it.layer.startMs }

internal fun Clip.focusSegment(segment: OverlaySegment?, all: List<OverlaySegment>): Clip = copy(
    videoOverlay = segment?.layer, otherOverlays = all.filterNot { it == segment },
    curves = curves.filterKeys { !it.overlay } + segment?.keys.orEmpty()
)

internal fun Clip.withSegmentsWithin(original: Clip): Clip {
    val parts = original.segments().mapNotNull { part ->
        val layer = part.layer
        val start = maxOf(startMs, layer.startMs)
        val end = minOf(endMs, layer.endMs ?: endMs)
        if (end <= start) return@mapNotNull null
        val source = overlaySourceAtNewStart(layer.sourceStartMs, original.overlayTimeUs(layer.startMs),
            original.overlayTimeUs(start)) ?: return@mapNotNull null
        if (source >= layer.durationMs) null
        else part.copy(layer = layer.copy(startMs = start, endMs = end, sourceStartMs = source))
    }
    return focusSegment(parts.firstOrNull(), parts)
}

internal fun Clip.overlayEnd(layer: VideoOverlayLayer): Long {
    val window = videoOverlayWindow(layer) ?: return layer.startMs
    return minOf(layer.endMs ?: endMs, startMs + (timeMap().sourceAt(window.offsetUs + window.durationUs) + 500) / 1000)
}

internal fun Clip.moveSegment(segment: OverlaySegment, target: Long, duplicate: Boolean = false): Clip {
    val layer = segment.layer
    val start = maxOf(startMs, layer.startMs)
    val length = overlayEnd(layer) - start
    if (length <= 0) return this
    val others = segments().filterNot { !duplicate && it == segment }.map {
        if (duplicate && it == segment) it.copy(layer = layer.copy(endMs = start + length)) else it
    }
    val low = others.filter { it.layer.startMs <= layer.startMs }.maxOfOrNull { overlayEnd(it.layer) }
        ?.coerceAtLeast(startMs) ?: startMs
    val high = minOf(endMs, others.firstOrNull { it.layer.startMs > layer.startMs }?.layer?.startMs ?: endMs) - length
    if (high < low) return this
    val at = target.coerceIn(low,high)
    val source = videoOverlayWindow(layer)?.sourceUs ?: return this
    val moved = segment.copy(layer = layer.copy(startMs = at, endMs = at + length, sourceStartMs = source / 1000),
        keys = segment.keys.shiftedBy(at - start))
    return focusSegment(moved, others + moved)
}

internal fun Clip.splitSegment(at: Long): Clip {
    val layer = videoOverlay ?: return this
    val source = overlaySourceAtNewStart(layer.sourceStartMs, overlayTimeUs(layer.startMs), overlayTimeUs(at)) ?: return this
    if (at <= maxOf(startMs, layer.startMs) || at >= overlayEnd(layer) || source >= layer.durationMs) return this
    val keys = curves.filterKeys { it.overlay }
    val left = OverlaySegment(layer.copy(endMs = at), keys)
    val right = OverlaySegment(layer.copy(startMs = at, sourceStartMs = source), keys)
    return focusSegment(right, otherOverlays + left + right)
}
