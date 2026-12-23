package com.framevideoeditor

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Test

class EditorAnimationTest {
    @Test fun firstLaterKeyAnchorsOriginalAtTrimStart() {
        val curves = emptyMap<EditChannel, List<EditKeyframe>>()
            .withKey(EditChannel.Glow, 3_000, .8f, 1_000, 0f)
        val glow = curves.getValue(EditChannel.Glow)
        assertEquals(0f, glow.valueAt(1_000), .001f)
        assertEquals(.4f, glow.valueAt(2_000), .001f)
        assertEquals(.8f, glow.valueAt(4_000), .001f)
    }

    @Test fun channelUpdatesPreserveOtherKeys() {
        val original = emptyMap<EditChannel, List<EditKeyframe>>()
            .withKey(EditChannel.Glow, 1_000, .8f, 0L, 0f)
            .withKey(EditChannel.X, 1_000, 45f, 0L, 0f)
        val updated = original.withKey(EditChannel.Glow, 1_000, .5f, 0L, 0f)
        assertEquals(2, updated.getValue(EditChannel.Glow).size)
        assertEquals(.5f, updated.getValue(EditChannel.Glow).valueAt(1_000), .001f)
        assertEquals(original[EditChannel.X], updated[EditChannel.X])
        assertEquals(45f, VideoTransform().at(updated, 1_000).x, .001f)
        assertEquals(.5f, VideoLook().at(updated, 1_000).strengths.getValue(FinishEffect.Glow), .001f)
    }

    @Test fun mirrorAndQuarterTurnRetainPhysicalAspect() {
        assertArrayEquals(floatArrayOf(1f, -1f, -1f, -1f, -1f, 1f, 1f, 1f),
            VideoTransform(mirrored = true).corners(2f), .001f)
        assertArrayEquals(floatArrayOf(.5f, -2f, .5f, 2f, -.5f, 2f, -.5f, -2f),
            VideoTransform(z = 90f).corners(2f), .001f)
    }
}
