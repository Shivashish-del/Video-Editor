package com.framevideoeditor

import org.junit.Assert.assertEquals
import org.junit.Test

class ClipKeyframesTest {
    @Test fun graphEditsReachEachRendererIndependently() {
        val curves = emptyMap<EditChannel, List<EditKeyframe>>()
            .withKey(EditChannel.Opacity, 1000, 0f, 0, 1f)
            .withKey(EditChannel.Scale, 1000, 2f, 0, 1f)
            .withKey(EditChannel.MaskFeather, 1000, .9f, 0, .1f)
            .withKey(EditChannel.Glow, 1000, .8f, 0, 0f)
        val look = VideoLook().at(curves, 500)
        assertEquals(.5f, look.opacity, .001f)
        assertEquals(.4f, look.value(EditChannel.Glow), .001f)
        assertEquals(1.5f, VideoTransform().at(curves, 500).scale, .001f)
        assertEquals(.5f, ClipMask(MaskShape.Oval).at(curves, 500).feather, .001f)
        assertEquals(1f, VideoLook().at(curves - EditChannel.Opacity, 500).opacity, .001f)
    }

    @Test fun speedKeepsSourceOffsetsAndEasing() {
        val keys = listOf(EditKeyframe(400, .5f, KeyEasing.Smooth), EditKeyframe(900, 2f))
        assertEquals(listOf(SpeedPoint(0f, .5f, KeyEasing.Smooth), SpeedPoint(.5f, 2f)),
            keys.toSpeedPoints(400, 1000))
    }
}
