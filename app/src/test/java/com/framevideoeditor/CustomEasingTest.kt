package com.framevideoeditor

import org.junit.Assert.*
import org.junit.Test

class CustomEasingTest {
    @Test fun horizontalHandlesControlTiming() {
        val early = KeyEasing.Custom(0f, 0f, 0f, 1f)
        assertEquals(.5f, early.apply(.125f), .00001f)
        assertEquals(.5f, early.copy(x1 = 1f, x2 = 1f).apply(.875f), .00001f)
    }

    @Test fun crossedHandlesRemainBounded() {
        val curve = KeyEasing.Custom(1f, 0f, 0f, 1f)
        val samples = (0..1000).map { curve.apply(it / 1000f) }
        assertEquals(0f, samples.first(), 0f)
        assertEquals(1f, samples.last(), 0f)
        assertTrue(samples.zipWithNext().all { (a,b) -> a <= b })
    }

    @Test fun easingBelongsToOutgoingSegment() {
        val keys = listOf(EditKeyframe(0, 0f, KeyEasing.Custom(0f, 0f, 0f, 1f)),
            EditKeyframe(1000, 1f, KeyEasing.Hold), EditKeyframe(2000, 0f))
        assertEquals(.5f, keys.valueAt(125, false), .00001f)
        assertEquals(0f, keys.valueAt(125, true), 0f)
        assertEquals(1f, keys.valueAt(1500, false), 0f)
    }
}
