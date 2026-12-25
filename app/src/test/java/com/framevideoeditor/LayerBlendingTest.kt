package com.framevideoeditor

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class LayerBlendingTest {
    @Test fun modesHaveStableRendererIdsAndLegacyProjectsDefaultToNormal() {
        assertEquals((0..19).toList(), LayerBlend.entries.map { it.id })
        assertEquals(LayerBlend.Normal, LayerBlend.fromSaved(""))
        assertEquals(LayerBlend.Normal, LayerBlend.fromSaved("unknown"))
        assertEquals(LayerBlend.Multiply, LayerBlend.fromSaved("Multiply"))
        assertNull(LayerBlend.Normal.group)
        assertEquals(listOf(LayerBlend.AlphaMask, LayerBlend.InvertedAlpha),
            LayerBlend.entries.filter { it.group == BlendGroup.Mask })
    }

    @Test fun changingBlendPreservesShapeOpacityKeyframesAndTrimTiming() {
        val shape = ShapeLayer("example", ShapeKind.Square, 1_000, 5_000, curves =
            emptyMap<EditChannel, List<EditKeyframe>>().withKey(EditChannel.ShapeOpacity, 3_000, .5f, 1_000, 1f))
        val changed = shape.copy(blend = LayerBlend.Screen).within(2_000, 4_000)
        assertEquals(LayerBlend.Screen, changed?.blend)
        assertEquals(.75f, requireNotNull(changed).at(2_000).opacity, .001f)
        assertEquals(.5f, changed.at(3_000).opacity, .001f)
    }
}
