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

    @Test fun filterAndMirrorStayAtPreviousValueUntilTheirKey() {
        val curves = emptyMap<EditChannel, List<EditKeyframe>>()
            .withKey(EditChannel.Filter, 1000, VideoFilter.Negative.ordinal.toFloat(), 0, 0f)
            .withKey(EditChannel.Mirror, 1000, 1f, 0, 0f)
        assertEquals(VideoFilter.None, VideoLook().at(curves, 999).filter)
        assertEquals(VideoFilter.Negative, VideoLook().at(curves, 1000).filter)
        assertEquals(false, VideoTransform().at(curves, 999).mirrored)
        assertEquals(true, VideoTransform().at(curves, 1000).mirrored)
    }

    @Test fun musicAutomationUsesProjectOffsetAndStartsEachClipAtItsOwnGain() {
        val gain = musicGainSchedule(
            listOf(AudioSection(1000, 0.4f, emptyList()),
                AudioSection(1000, 0f, listOf(EditKeyframe(0, 0f), EditKeyframe(1000, 1f)))),
            fallback = 0.8f
        )
        assertEquals(0.4f, gain(999), .001f)
        assertEquals(0f, gain(1000), .001f)
        assertEquals(0.5f, gain(1500), .001f)
    }

    @Test fun imageCurveChangesOnlyItsOwnProperty() {
        val curves = emptyMap<EditChannel, List<EditKeyframe>>()
            .withKey(EditChannel.LayerOpacity, 1000, 0f, 0, 1f)
        val layer = StickerTransform(scale = 1.5f).at(curves, 500)
        assertEquals(0.5f, layer.opacity, .001f)
        assertEquals(1.5f, layer.scale, .001f)
    }
}
