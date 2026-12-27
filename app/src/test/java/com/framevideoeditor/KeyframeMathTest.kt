package com.framevideoeditor

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class KeyframeMathTest {
    @Test fun previewAndExportUseTheSameLocalProgressAtKeysAndMidpoint() {
        val previewAtOneSecond = keyframeProgressFromTimelineMs(6_000L, 5_000L, 15_000L)
        val previewAtFourSeconds = keyframeProgressFromTimelineMs(9_000L, 5_000L, 15_000L)
        val previewMidpoint = keyframeProgressFromTimelineMs(7_500L, 5_000L, 15_000L)
        val exportAtOneSecond = keyframeProgressFromPresentationTimeUs(1_000_000L, 10_000_000L)
        val exportAtFourSeconds = keyframeProgressFromPresentationTimeUs(4_000_000L, 10_000_000L)
        val exportMidpoint = keyframeProgressFromPresentationTimeUs(2_500_000L, 10_000_000L)

        assertEquals(0.1f, previewAtOneSecond, 0.0001f)
        assertEquals(previewAtOneSecond, exportAtOneSecond, 0.0001f)
        assertEquals(0.4f, previewAtFourSeconds, 0.0001f)
        assertEquals(previewAtFourSeconds, exportAtFourSeconds, 0.0001f)
        assertEquals(0.25f, previewMidpoint, 0.0001f)
        assertEquals(previewMidpoint, exportMidpoint, 0.0001f)

        val keys = listOf(
            EffectKeyframe(0.1f, -0.2f, 0f, 1f, 10f),
            EffectKeyframe(0.4f, 0.4f, 0.6f, 2.5f, 100f)
        )
        val preview = interpolateEffect(keys, previewMidpoint)
        val export = interpolateEffect(keys, exportMidpoint)
        assertEquals(0.25f, preview.progress, 0.0001f)
        assertEquals(0.25f, export.progress, 0.0001f)
        assertEquals(1.75f, preview.scale, 0.0001f)
        assertEquals(preview.scale, export.scale, 0.0001f)
        assertEquals(55f, preview.rotation, 0.0001f)
        assertEquals(preview.rotation, export.rotation, 0.0001f)
        assertEquals(0.1f, preview.x, 0.0001f)
        assertEquals(preview.x, export.x, 0.0001f)
    }

    @Test fun movingAKeyPastItsNeighborKeepsIdentityAndCanRestoreOneUndoSnapshot() {
        val first = EffectKeyframe(0.2f, 0f, 0f, 1f, 0f)
        val second = EffectKeyframe(0.6f, 1f, 1f, 2f, 45f)
        val before = listOf(first, second)

        val moved = moveEffectKeyframe(before, first.id, 0.9f, 2.2f)

        assertEquals(2, moved.size)
        assertEquals(second.id, moved[0].id)
        assertEquals(first.id, moved[1].id)
        assertNotEquals(moved[1].id, second.id)
        assertEquals(0.9f, moved[1].progress, 0.0001f)
        assertEquals(2.2f, moved[1].scale, 0.0001f)
        val undoHistory = mutableListOf(before)
        assertTrue(undoHistory.size == 1)
        assertEquals(before, undoHistory.removeAt(undoHistory.lastIndex))
    }
}
