package com.framevideoeditor

import com.framevideoeditor.domain.*
import org.junit.Assert.*
import org.junit.Test

class TimelineInteractionTest {
    @Test fun rippleDeleteClosesTheGap() {
        val clips = listOf(ClipLayout("a", TimelineRange(0, 1000)), ClipLayout("b", TimelineRange(1000, 2500)))
        val result = rippleDelete(clips, "a")
        assertEquals(0L, result.single().range.startMs)
        assertEquals(1500L, result.single().range.endMs)
    }
    @Test fun playheadUsesSnapThreshold() {
        val view = TimelineViewport(10000, 100f)
        assertEquals(1000L, playheadFromPixel(view, 102f, 10000, listOf(SnapPoint(1000, "edge"))))
    }
    @Test fun trimHandleClampsToValidRange() {
        val view = TimelineViewport(10000, 100f)
        val result = trimHandleFromPixel(view, 0f, TimelineRange(1000, 5000), 10000, false)
        assertEquals(1001L, result.endMs)
    }
}