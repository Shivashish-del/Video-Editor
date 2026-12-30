package com.framevideoeditor

import org.junit.Assert.assertEquals
import org.junit.Test

class ColorScopeAnalysisTest {
    @Test fun waveformRetainsHorizontalPositionAndCountsNearExtremes() {
        val frame = analyzeScopeFrame(intArrayOf(0x000000, 0xFFFFFF, 0x808080, 0x808080), 2)
        assertEquals(1, frame.traces[0][0])
        assertEquals(1, frame.traces[0][SCOPE_LEVELS + 100])
        assertEquals(2, frame.histogram[50])
        assertEquals(1, frame.nearBlack)
        assertEquals(1, frame.nearWhite)
        assertEquals(4, frame.total)
    }

    @Test fun lumaUsesChannelWeightsWhileParadeKeepsChannelsIndependent() {
        val frame = analyzeScopeFrame(intArrayOf(0xFF0000, 0x00FF00, 0x0000FF), 3)
        assertEquals(1, frame.histogram[21])
        assertEquals(1, frame.histogram[72])
        assertEquals(1, frame.histogram[7])
        assertEquals(1, frame.traces[1][100])
        assertEquals(1, frame.traces[2][SCOPE_LEVELS + 100])
        assertEquals(1, frame.traces[3][2 * SCOPE_LEVELS + 100])
        assertEquals(0, frame.nearWhite)
    }

    @Test fun vectorscopeCentersGraysAndSeparatesPrimaryColors() {
        val frame = analyzeScopeFrame(intArrayOf(0, 0x777777, 0xFFFFFF, 0xFF0000, 0x0000FF), 5)
        assertEquals(3, frame.chroma[50 * SCOPE_LEVELS + 50])
        assertEquals(1, frame.chroma[39])
        assertEquals(1, frame.chroma[55 * SCOPE_LEVELS + 100])
        assertEquals(frame.total, frame.chroma.sum())
    }
}
