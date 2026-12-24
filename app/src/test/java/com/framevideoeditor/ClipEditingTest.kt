package com.framevideoeditor

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ClipEditingTest {
    @Test fun trimHandlesKeepRangeWithinSourceAndPreventCrossing() {
        assertEquals(3_000L, draggedTrimTime(true, 2_000, 6_000, 9_000, .25f))
        assertEquals(5_900L, draggedTrimTime(true, 2_000, 6_000, 9_000, 2f))
        assertEquals(0L, draggedTrimTime(true, 2_000, 6_000, 9_000, -2f))
        assertEquals(2_100L, draggedTrimTime(false, 2_000, 6_000, 9_000, -2f))
        assertEquals(9_000L, draggedTrimTime(false, 2_000, 6_000, 9_000, 2f))
    }

    @Test fun dragCommitsOnlyAfterCrossingTheNextSlotMidpoint() {
        assertEquals(1, clipDropIndex(1, 82f, 192f, 4))
        assertEquals(2, clipDropIndex(1, 103f, 192f, 4))
        assertEquals(0, clipDropIndex(1, -103f, 192f, 4))
        assertEquals(3, clipDropIndex(1, 800f, 192f, 4))
    }

    @Test fun overlayIsPositionedInOutputTimeAndStopsAtTheClipEnd() {
        val window = overlayWindow(2_000, 0, 5_000, 1_000, 6_000) { (it - 1_000) * 500 }
        assertEquals(VideoOverlayWindow(500_000, 0, 2_000_000), window)
        assertNull(overlayWindow(6_000, 0, 5_000, 1_000, 6_000) { (it - 1_000) * 500 })
    }

    @Test fun trimmingAnOverlayKeepsItsRemainingFramesAlignedToTheMainClip() {
        val source = requireNotNull(overlaySourceAtNewStart(500, 1_000_000, 2_000_000))
        val before = overlayWindow(1_000, 500, 8_000, 0, 6_000) { it * 1_000 }
        val after = overlayWindow(2_000, source, 8_000, 0, 4_000) { it * 1_000 }
        assertEquals(1_500L, source)
        assertEquals(VideoOverlayWindow(2_000_000, 1_500_000, 2_000_000), after)
        assertEquals(before!!.sourceUs + after!!.offsetUs - before.offsetUs, after.sourceUs)
    }

    @Test fun trimmingPastOverlayStartAdvancesItsSourceVideo() {
        val window = overlayWindow(1_000, 600, 3_000, 2_000, 8_000) { (it - 2_000) * 1000 }
        assertEquals(VideoOverlayWindow(0, 1_600_000, 1_400_000), window)
    }
}
