package com.framevideoeditor

import com.framevideoeditor.domain.NullGroupTargets
import com.framevideoeditor.domain.perspectiveDepthScale
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class NullTransformTest {
    @Test fun depthMovesClearlyForwardAndBackward() {
        assertEquals(0.25f, perspectiveDepthScale(-2f), 0.001f)
        assertEquals(1f, perspectiveDepthScale(0f), 0.001f)
        assertEquals(4f, perspectiveDepthScale(2f), 0.001f)
        assertTrue(perspectiveDepthScale(-1f) < perspectiveDepthScale(0f))
        assertTrue(perspectiveDepthScale(1f) > perspectiveDepthScale(0f))
    }

    @Test fun nullGroupIncludesSelectedLayersAndKeepsIndicesAfterRemoval() {
        val grouped = NullGroupTargets(video = true, text = true).toggleSticker(1).toggleSticker(3)
        assertTrue(grouped.video)
        assertTrue(grouped.text)
        assertTrue(1 in grouped.stickerIndices)
        assertTrue(3 in grouped.stickerIndices)
        val afterDelete = grouped.removeSticker(1)
        assertTrue(1 !in afterDelete.stickerIndices)
        assertTrue(2 in afterDelete.stickerIndices)
    }
}
