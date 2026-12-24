package com.framevideoeditor

import kotlin.random.Random
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class CameraTrackingTest {
    @Test fun findsTheSamePatchAfterAFrameMoves() {
        val width = 56
        val height = 48
        val random = Random(21)
        val input = IntArray(width * height) { random.nextInt(256) }
        val first = TrackingFrame(width, height, input)
        val shifted = IntArray(width * height) { index ->
            val x = index % width - 7
            val y = index / width + 5
            if (x in 0 until width && y in 0 until height) input[y * width + x] else 0
        }
        val reference = requireNotNull(normalizedPatch(requireNotNull(first.sample(26, 26))))
        assertEquals(33 to 21, TrackingFrame(width, height, shifted).match(reference, 26, 26))
        assertNull(normalizedPatch(FloatArray(81) { 115f }))
    }

    @Test fun trackedPointBecomesEditableCameraPan() {
        val track = listOf(TrackedPoint(2_000, .3f, .5f), TrackedPoint(3_000, .7f, .2f))
        val zoom = listOf(EditKeyframe(0, 1f), EditKeyframe(3_000, 2f))
        val curves = trackingCameraCurves(mapOf(EditChannel.CameraZoom to zoom), track, 0, CameraPose())
        assertEquals(zoom, curves.getValue(EditChannel.CameraZoom))
        val pose = CameraPose().at(curves, 3_000)
        val (x, y) = pose.project(.4f, .6f, 16f / 9f)
        assertEquals(0f, x, .0001f)
        assertEquals(0f, y, .0001f)
        assertEquals(2f, pose.zoom, .0001f)
    }
}
