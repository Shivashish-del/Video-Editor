package com.framevideoeditor

import com.framevideoeditor.domain.*
import org.junit.Assert.assertEquals
import org.junit.Test

class TimelineControllerTest {
    @Test fun controllerSnapsAndClampsPlayhead() {
        val controller = TimelineController(TimelineViewport(5000L, 100f))
        controller.movePlayhead(101f, listOf(SnapPoint(1000L, "edge")))
        assertEquals(1000L, controller.playheadMs)
        controller.movePlayhead(10000f, emptyList())
        assertEquals(5000L, controller.playheadMs)
    }
    @Test fun controllerZoomStaysWithinBounds() {
        val controller = TimelineController(TimelineViewport(5000L, 80f))
        controller.zoomBy(10f)
        assertEquals(480f, controller.viewport.pixelsPerSecond, 0f)
        controller.zoomBy(0.001f)
        assertEquals(24f, controller.viewport.pixelsPerSecond, 0f)
    }
}