package com.framevideoeditor

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ClipEditingTest {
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

    @Test fun trimmingPastOverlayStartAdvancesItsSourceVideo() {
        val window = overlayWindow(1_000, 600, 3_000, 2_000, 8_000) { (it - 2_000) * 1000 }
        assertEquals(VideoOverlayWindow(0, 1_600_000, 1_400_000), window)
    }
}
