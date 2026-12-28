package com.framevideoeditor

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ExportSizeTest {
    @Test fun rejectsSilentResolutionFallback() {
        val uhd = ExportSize.forCanvas(2160, 16f / 9)
        assertEquals(ExportSize(3840, 2160), uhd)
        assertTrue(uhd.accepts(3840, 2160, 0))
        assertFalse(uhd.accepts(1920, 1080, 0))
        assertFalse(uhd.accepts(3840, 2160, 90))
    }

    @Test fun checksPortraitDisplaySizeIncludingMuxerRotation() {
        val portrait = ExportSize.forCanvas(1080, 9f / 16)
        assertEquals(ExportSize(1080, 1920), portrait)
        assertTrue(portrait.accepts(1920, 1080, 90))
        assertTrue(portrait.accepts(1920, 1080, 270))
        assertTrue(portrait.accepts(1080, 1920, 0))
        assertFalse(portrait.accepts(720, 1280, 0))
    }

    @Test fun keepsNonWidescreenProjectsEvenSized() {
        assertEquals(ExportSize(1080, 1080), ExportSize.forCanvas(1080, 1f))
        assertEquals(ExportSize(1080, 1350), ExportSize.forCanvas(1080, 4f / 5))
        assertEquals(0, ExportSize.forCanvas(1080, 1.501f).width % 2)
    }
}
