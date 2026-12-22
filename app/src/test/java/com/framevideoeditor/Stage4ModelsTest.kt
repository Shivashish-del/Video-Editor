package com.framevideoeditor

import com.framevideoeditor.domain.CanvasPreset
import com.framevideoeditor.domain.CaptionCue
import com.framevideoeditor.domain.activeCaptionAt
import com.framevideoeditor.domain.canvasOutputSize
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class Stage4ModelsTest {
    @Test fun captionCueUsesInclusiveStartAndExclusiveEnd() {
        val cue = CaptionCue(100, 500, "Hello")
        assertNull(activeCaptionAt(listOf(cue), 99))
        assertEquals(cue, activeCaptionAt(listOf(cue), 100))
        assertEquals(cue, activeCaptionAt(listOf(cue), 499))
        assertNull(activeCaptionAt(listOf(cue), 500))
    }

    @Test fun captionLookupUsesFirstMatchingCue() {
        val earlier = CaptionCue(100, 300, "First")
        val later = CaptionCue(200, 400, "Second")
        assertEquals(earlier, activeCaptionAt(listOf(earlier, later), 250))
    }

    @Test fun canvasPresetsProduceEvenOutputDimensions() {
        assertEquals(1080, canvasOutputSize(1080, CanvasPreset.PORTRAIT.aspectRatio).height)
        assertEquals(606, canvasOutputSize(1080, CanvasPreset.PORTRAIT.aspectRatio).width)
        assertEquals(1920, canvasOutputSize(1080, CanvasPreset.LANDSCAPE.aspectRatio).width)
        assertEquals(1080, canvasOutputSize(1080, CanvasPreset.SQUARE.aspectRatio).width)
        assertEquals(720, canvasOutputSize(721, 2f / 3f).height)
    }
}
