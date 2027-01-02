package com.framevideoeditor

import org.junit.Assert.*
import org.junit.Test

class PreviewPlaybackTest {
    @Test fun driftRequiresPersistentErrorAndAllowsDecoderToSettle() {
        val guard = DriftGuard()
        assertFalse(guard.needsSeek(120, 0))
        assertFalse(guard.needsSeek(60, 120))
        assertFalse(guard.needsSeek(-120, 200))
        assertFalse(guard.needsSeek(-130, 340))
        assertTrue(guard.needsSeek(-110, 370))
        assertFalse(guard.needsSeek(-500, 550))
        assertTrue(guard.needsSeek(500, 1150))
        assertFalse(guard.needsSeek(5, 2000))
    }

    @Test fun endTickCannotSilenceTheSharedSinkBetweenPlaylistItems() {
        assertEquals(3999L,inlineSample(4000,4000))
        assertEquals(3999L,inlineSample(4023,4000))
        assertEquals(155L,inlineSample(155,4000))
        assertEquals(0L,inlineSample(0,1))
    }

    @Test fun ordinaryPlaybackJitterNeverSeeks() {
        val guard = DriftGuard()
        for (t in 0L..682_000L step 25L) assertFalse(guard.needsSeek(t % 150 - 75, t))
    }
}
