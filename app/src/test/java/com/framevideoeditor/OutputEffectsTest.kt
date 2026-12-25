package com.framevideoeditor

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class OutputEffectsTest {
    @Test fun textCountersAndRevealsUseTheLayerKeyframes() {
        val layer = TimedTextLayer("counter", "100 → 0", 1_000, 3_000)
            .withTextEffect(FinishEffect.CountUpDown, .5f)
            .copy(curves = mapOf(EditChannel.CountUpDown to listOf(EditKeyframe(1_000, 0f), EditKeyframe(3_000, 1f))))
        assertEquals("100", layer.textEffectFrame(1_000).label)
        assertEquals("50", layer.textEffectFrame(2_000).label)
        assertEquals("100 → 0", layer.textEffectFrame(2_000, bypass = true).label)
        val reveal = layer.copy(text = "a\u0301b", textEffectsStrength = emptyMap(), curves = mapOf(
            EditChannel.TextProgress to listOf(EditKeyframe(1_000, .5f))
        ))
        assertEquals("a\u0301", reveal.textEffectFrame(1_000).label)
    }

    @Test fun timecodeUsesOutputElapsedTimeAndTextComparePreservesPosition() {
        val layer = TimedTextLayer("time", "Label", 4_000, 68_000, x = .4f)
            .withTextEffect(FinishEffect.Timecode, 1f)
            .withTextEffect(FinishEffect.TextTransform, 1f)
        assertEquals("00:01:01", layer.textEffectFrame(54_000, elapsedMs = 61_000).label)
        assertEquals(.4f, layer.textEffectFrame(8_000, bypass = true).pose.x, .001f)
        assertFalse(layer.withTextEffect(FinishEffect.Timecode, 0f).textEffectsStrength.containsKey(FinishEffect.Timecode))
    }

    @Test fun animatedVisibilityAndTemporalEffectsActivateTheRightRenderPasses() {
        val curves = mapOf(EditChannel.EchoKeyframes to listOf(EditKeyframe(0, .8f), EditKeyframe(1_000, 0f)),
            EditChannel.Feather to listOf(EditKeyframe(0, .3f)))
        val look = VideoLook().withValue(EditChannel.ChannelRemapRgb, .5f)
        assertEquals(setOf(EffectCategory.Other, EffectCategory.Visibility), outputCatalogGroups(look, curves))
        assertTrue(usesTemporalEffects(look, curves))
        assertEquals(.4f, look.temporalFinish(curves, 500).echo, .001f)
    }

    @Test fun holdClockReusesFramesAndResetsAfterSeekOrDisable() {
        val clock = HoldFrameClock()
        assertTrue(clock.capture(0, 1f))
        assertFalse(clock.capture(100_000, 1f))
        assertTrue(clock.capture(350_000, 1f))
        assertTrue(clock.capture(80_000, 1f))
        assertFalse(clock.capture(90_000, 0f))
        assertTrue(clock.capture(100_000, 1f))
        clock.reset()
        assertTrue(clock.capture(110_000, 1f))
    }
}
