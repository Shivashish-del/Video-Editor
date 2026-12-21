package com.framevideoeditor

import com.framevideoeditor.domain.*
import org.junit.Assert.assertEquals
import org.junit.Test

class Stage2TimelineCoverageTest {
    @Test fun reorderRebuildsContiguousTimeline() {
        val input = listOf(
            ClipLayout("a", TimelineRange(0, 1000)),
            ClipLayout("b", TimelineRange(1000, 3000)),
            ClipLayout("c", TimelineRange(3000, 3500))
        )
        val output = reorderLayouts(input, 2, 0)
        assertEquals(listOf("c", "a", "b"), output.map { it.clipId })
        assertEquals(listOf(0L, 500L, 1500L), output.map { it.range.startMs })
    }

    @Test fun rippleDeleteMaintainsFollowingDurations() {
        val input = listOf(
            ClipLayout("a", TimelineRange(0, 1000)),
            ClipLayout("b", TimelineRange(1000, 2200)),
            ClipLayout("c", TimelineRange(2200, 3000))
        )
        val output = rippleDelete(input, "b")
        assertEquals(listOf("a", "c"), output.map { it.clipId })
        assertEquals(TimelineRange(1000, 1800), output[1].range)
    }
}