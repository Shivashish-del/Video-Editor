package com.framevideoeditor

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Test

class ShapeLayerTest {
    @Test fun allReferencePresetsCanStartAtThePlayhead() {
        assertEquals(15, ShapeKind.entries.size)
        assertEquals(listOf(ShapeKind.Arc, ShapeKind.Line), ShapeKind.entries.filter { it.open })
        for (kind in ShapeKind.entries) {
            val layer = requireNotNull(newShapeLayer(kind.name, kind, 4_000, 2_000, 6_000))
            assertEquals(kind, layer.kind)
            assertEquals(!kind.open, layer.filled)
            assertEquals(4_000L, layer.startMs)
            assertEquals(6_000L, layer.endMs)
            assertFalse(layer.visibleAt(6_000))
            assertNull(layer.within(0, 3_000))
        }
    }

    @Test fun clipSplittingKeepsShapeTimingAndExistingAnimation() {
        val source = requireNotNull(newShapeLayer("star", ShapeKind.Star, 4_000, 1_000, 10_000))
        val animated = source.copy(curves = emptyMap<EditChannel, List<EditKeyframe>>()
            .withKey(EditChannel.ShapeSize, 6_000, .8f, source.startMs, source.pose.size))
        val first = requireNotNull(animated.within(1_000, 5_000))
        val second = requireNotNull(animated.within(5_000, 10_000))
        assertEquals(5_000L, first.endMs)
        assertEquals(5_000L, second.startMs)
        assertEquals(7_000L, second.endMs)
        assertEquals(animated.at(5_000).size, second.at(5_000).size, .001f)
    }

    @Test fun draggingUpdatesKeyedAxesWithoutChangingOtherCurves() {
        val layer = ShapeLayer("circle", ShapeKind.Circle, 1_000, 4_000,
            curves = emptyMap<EditChannel, List<EditKeyframe>>()
                .withKey(EditChannel.ShapeX, 3_000, .2f, 1_000, 0f)
                .withKey(EditChannel.ShapeRotation, 3_000, 25f, 1_000, 0f))
        val moved = layer.movedBy(.4f, -.3f, 2_000)
        assertEquals(.5f, moved.at(2_000).x, .001f)
        assertEquals(-.3f, moved.at(2_000).y, .001f)
        assertEquals(.2f, moved.at(3_000).x, .001f)
        assertEquals(layer.curves[EditChannel.ShapeRotation], moved.curves[EditChannel.ShapeRotation])
    }
}
