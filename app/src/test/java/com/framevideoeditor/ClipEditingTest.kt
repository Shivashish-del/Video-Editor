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

    @Test fun dropUsesPlaybackTimeAndFiveSecondHold() {
        val cuts = listOf(0L, 500L, 4500L, 6000L)
        assertEquals(5000L, MOVE_HOLD_MS)
        assertEquals(0, clipAtTime(cuts,-1))
        assertEquals(1, clipAtTime(cuts,500))
        assertEquals(1, clipAtTime(cuts,4499))
        assertEquals(2, clipAtTime(cuts,6000))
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
