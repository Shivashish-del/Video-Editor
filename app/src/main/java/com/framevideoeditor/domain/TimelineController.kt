package com.framevideoeditor.domain

class TimelineController(
    initialViewport: TimelineViewport = TimelineViewport(0L),
    private val snapThresholdMs: Long = 120L
) {
    var viewport: TimelineViewport = initialViewport
        private set
    var playheadMs: Long = 0L
        private set

    fun setDuration(durationMs: Long) {
        viewport = viewport.copy(durationMs = durationMs.coerceAtLeast(0L))
        playheadMs = playheadMs.coerceIn(0L, viewport.durationMs)
    }

    fun zoomBy(factor: Float) {
        viewport = viewport.zoom(factor)
    }

    fun scrollBy(deltaMs: Long) {
        val maxScroll = (viewport.durationMs - 1000L).coerceAtLeast(0L)
        viewport = viewport.copy(scrollMs = (viewport.scrollMs + deltaMs).coerceIn(0L, maxScroll))
    }

    fun movePlayhead(pixel: Float, snapPoints: List<SnapPoint>) {
        val raw = viewport.timeAt(pixel).coerceIn(0L, viewport.durationMs)
        playheadMs = nearestSnap(raw, snapPoints, snapThresholdMs)?.timeMs ?: raw
    }

    fun trim(range: TimelineRange, pixel: Float, startHandle: Boolean): TimelineRange =
        trimHandleFromPixel(viewport, pixel, range, viewport.durationMs, startHandle)
}