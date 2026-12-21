package com.framevideoeditor

import com.framevideoeditor.domain.*
import org.junit.Assert.*
import org.junit.Test

class TimelineMathTest {
    @Test fun trimRangeRejectsInvalidBounds() {
        assertTrue(TimelineRange(100, 900).isValid(1000))
        assertFalse(TimelineRange(0, 0).isValid(1000))
        assertFalse(TimelineRange(0, 1001).isValid(1000))
    }
    @Test fun snappingChoosesNearestPointWithinThreshold() {
        val points = listOf(SnapPoint(1000, "clip"), SnapPoint(2000, "marker"))
        assertEquals("clip", nearestSnap(1080, points, 100)?.label)
        assertNull(nearestSnap(1300, points, 100))
    }
    @Test fun viewportMapsTimeAndZoomsWithinBounds() {
        val view = TimelineViewport(120000, 80f)
        assertEquals(2500L, view.timeAt(200f))
        assertEquals(160f, view.zoom(2f).pixelsPerSecond, 0f)
        assertEquals(24f, view.zoom(0.01f).pixelsPerSecond, 0f)
    }
}