package com.framevideoeditor

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Test

class EditorAnimationTest {
    @Test fun addedCatalogEffectsAreReachableFromTheirReferenceSections() {
        val additions = catalogVideoEffects + catalogDrawingEffects
        assertEquals(67, additions.size)
        assertEquals(64, catalogVideoEffects.size)
        val sections = listOf(EffectGalleryFilter.ColorLight, EffectGalleryFilter.DrawingEdge,
            EffectGalleryFilter.Blur, EffectGalleryFilter.Distort)
        check(additions.all { effect -> sections.any { it.includes(effect) } })
        check(EffectGalleryFilter.Blur.includes(FinishEffect.Mosaic))
        check(EffectGalleryFilter.DrawingEdge.includes(FinishEffect.Glow))
        check(EffectGalleryFilter.ColorLight.includes(FinishEffect.RgbSplit))
    }

    @Test fun drawingFinishUsesKeyframedProgressAndKeepsOtherStrokeControls() {
        val base = VideoLook().withValue(EditChannel.StrokeTaper, .35f)
        val curves = emptyMap<EditChannel, List<EditKeyframe>>()
            .withKey(EditChannel.DrawingProgress, 1_000, .8f, 0L, 0f)
        assertEquals(1f, base.drawingFinish().progress, .001f)
        assertEquals(0f, base.at(curves, 0).drawingFinish(progressKeyed = true).progress, .001f)
        val middle = base.at(curves, 500).drawingFinish(progressKeyed = true)
        assertEquals(.4f, middle.progress, .001f)
        assertEquals(.35f, middle.taper, .001f)
    }

    @Test fun everyGalleryEffectHasItsOwnSavedAnimationChannel() {
        assertEquals(201, FinishEffect.entries.size)
        val animatableEffects = FinishEffect.entries.filterNot { it == FinishEffect.ParentingHelper }
        val registered = EditChannel.entries.filter { it.effect != null }.mapNotNull { it.effect }
        assertEquals(animatableEffects, registered)
        animatableEffects.forEach { effect ->
            val channel = EditChannel.valueOf(effect.name)
            check(channel.picture)
            val static = VideoLook().withValue(channel, .65f)
            assertEquals(.65f, static.value(channel), .001f)
            val curves = emptyMap<EditChannel, List<EditKeyframe>>().withKey(channel, 1_000, .8f, 0, 0f)
            assertEquals(.4f, static.at(curves, 500).value(channel), .001f)
        }
    }

    @Test fun comparingEffectsLeavesColorAndFiltersInPlace() {
        val look = VideoLook(brightness = .2f, filter = VideoFilter.Amber)
            .withValue(EditChannel.GaussianBlur, .8f).withValue(EditChannel.Dither, .5f)
        val compared = look.withoutEffects()
        assertEquals(0f, compared.value(EditChannel.GaussianBlur), .001f)
        assertEquals(0f, compared.value(EditChannel.Dither), .001f)
        assertEquals(.2f, compared.brightness, .001f)
        assertEquals(VideoFilter.Amber, compared.filter)
    }

    @Test fun blurGroupHasIndependentAnimatedStrengths() {
        val blur = FinishEffect.entries.filter { it.category == EffectCategory.Blur }
        assertEquals(listOf(FinishEffect.Blur, FinishEffect.GaussianBlur, FinishEffect.DirectionalBlur,
            FinishEffect.ZoomBlur, FinishEffect.SpinBlur, FinishEffect.TiltShift), blur.take(6))
        val curves = emptyMap<EditChannel, List<EditKeyframe>>()
            .withKey(EditChannel.GaussianBlur, 1_000, .8f, 0, 0f)
            .withKey(EditChannel.SpinBlur, 1_000, .4f, 0, 0f)
        val base = VideoLook().withValue(EditChannel.TurbulentDisplace, .6f)
        val midpoint = base.at(curves, 500)
        assertEquals(.4f, midpoint.value(EditChannel.GaussianBlur), .001f)
        assertEquals(.2f, midpoint.value(EditChannel.SpinBlur), .001f)
        assertEquals(.6f, midpoint.value(EditChannel.TurbulentDisplace), .001f)
        assertEquals(0f, midpoint.value(EditChannel.ZoomBlur), .001f)
    }

    @Test fun newEffectsHaveIndependentKeyframeChannels() {
        val effects = listOf(FinishEffect.LightLeak, FinishEffect.Duotone, FinishEffect.Fisheye, FinishEffect.InkOutline)
        effects.forEach { effect ->
            val channel = EditChannel.valueOf(effect.name)
            check(channel.picture && channel.effect == effect)
            val base = VideoLook(strengths = mapOf(FinishEffect.Glow to .3f))
            val curves = emptyMap<EditChannel, List<EditKeyframe>>().withKey(channel, 1_000, .8f, 0, 0f)
            val look = base.at(curves, 500)
            assertEquals(.4f, look.value(channel), .001f)
            assertEquals(.3f, look.value(EditChannel.Glow), .001f)
        }
    }

    @Test fun textStartsAtPlayheadAndSurvivesClipSplit() {
        val text = requireNotNull(newTextLayer("title", 2_000, 1_000, 8_000))
        assertEquals(2_000L, text.startMs)
        assertEquals(5_000L, text.endMs)
        assertEquals(3_500L, text.within(1_000, 3_500)?.endMs)
        assertEquals(3_500L, text.within(3_500, 8_000)?.startMs)
        assertEquals(null, text.within(5_000, 8_000))
        assertEquals(false, text.visibleAt(5_000))
    }

    @Test fun exposureKeyframesKeepWarmthAndContrastIndependent() {
        val look = VideoLook().withValue(EditChannel.Warmth, .3f)
            .withValue(EditChannel.Contrast, 1.2f)
        val curves = emptyMap<EditChannel, List<EditKeyframe>>()
            .withKey(EditChannel.Exposure, 1_000, 1f, 0, 0f)
        val animated = look.at(curves, 500)
        assertEquals(.5f, animated.value(EditChannel.Exposure), .001f)
        assertEquals(.3f, animated.value(EditChannel.Warmth), .001f)
        assertEquals(1.2f, animated.value(EditChannel.Contrast), .001f)
        assertEquals(0f, animated.value(EditChannel.Highlights), .001f)
    }

    @Test fun tintAndVibranceAnimateIndependentlyAndResetPreservesEffects() {
        val base = VideoLook(filter = VideoFilter.Amber, strengths = mapOf(FinishEffect.Glow to .6f))
            .withValue(EditChannel.Vibrance, .25f)
            .withValue(EditChannel.Whites, -.2f)
        val curves = emptyMap<EditChannel, List<EditKeyframe>>()
            .withKey(EditChannel.Tint, 1_000, .8f, 0, 0f)
        val adjusted = base.at(curves, 500)
        assertEquals(.4f, adjusted.value(EditChannel.Tint), .001f)
        assertEquals(.25f, adjusted.value(EditChannel.Vibrance), .001f)
        assertEquals(-.2f, adjusted.value(EditChannel.Whites), .001f)
        val reset = adjusted.withoutAdjustments()
        assertEquals(base.filter, reset.filter)
        assertEquals(base.strengths, reset.strengths)
        assertEquals(0f, reset.value(EditChannel.Tint), .001f)
        assertEquals(0f, reset.value(EditChannel.Vibrance), .001f)
    }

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

    @Test fun positionMovesTheRotatedClipOnFrameAxes() {
        val rotated = VideoTransform(x = 25f, y = -10f, z = 90f, mirrored = true)
        val placed = rotated.copy(positionX = .25f, positionY = -.2f)
        val before = rotated.corners(16f / 9f)
        val after = placed.corners(16f / 9f)
        for (vertex in 0..3) {
            assertEquals(.5f, after[vertex * 2] - before[vertex * 2], .0001f)
            assertEquals(-.4f, after[vertex * 2 + 1] - before[vertex * 2 + 1], .0001f)
        }
    }

    @Test fun depthMovesCloserOrFartherWithoutChangingRotationOrOtherPositionAxes() {
        val base = VideoTransform(z = 25f, positionX = .1f)
        val curves = emptyMap<EditChannel, List<EditKeyframe>>()
            .withKey(EditChannel.PositionZ, 1_000, 1f, 0, 0f)
            .withKey(EditChannel.PositionY, 1_000, .2f, 0, 0f)
        val animated = base.at(curves, 500)
        assertEquals(.5f, animated.positionZ, .0001f)
        assertEquals(.1f, animated.positionY, .0001f)
        assertEquals(.1f, animated.positionX, .0001f)
        assertEquals(25f, animated.z, .0001f)
        val far = VideoTransform(positionZ = -1f).corners(1f)[0]
        val near = VideoTransform(positionZ = 1f).corners(1f)[0]
        org.junit.Assert.assertTrue(far > -1f && near < -1f)
    }

    @Test fun keyframeCurvesKeepChromaSettingsAndEffectsIndependent() {
        val curves = emptyMap<EditChannel, List<EditKeyframe>>()
            .withKey(EditChannel.KeyTolerance, 1000, .75f, 0, .35f)
            .withKey(EditChannel.Grain, 1000, .5f, 0, 0f)
        val key = ChromaKey(enabled = true, color = KeyColor.Blue).at(curves, 500)
        assertEquals(.55f, key.tolerance, .001f)
        assertEquals(.2f, key.softness, .001f)
        assertEquals(KeyColor.Blue, key.color)
        val finish = VideoLook().at(curves, 500)
        assertEquals(.25f, finish.strengths.getValue(FinishEffect.Grain), .001f)
        assertEquals(1, finish.strengths.size)
    }

    @Test fun cutoutControlsAndNewEffectAnimateIndependently() {
        val curves = emptyMap<EditChannel, List<EditKeyframe>>()
            .withKey(EditChannel.CutoutAmount, 1_000, 0f, 0, 1f)
            .withKey(EditChannel.Neon, 1_000, .8f, 0, 0f)
        val removal = BackgroundRemoval(enabled = true).at(curves, 500)
        assertEquals(.5f, removal.amount, .001f)
        assertEquals(.35f, removal.feather, .001f)
        assertEquals(1f, BackgroundRemoval().at(curves, 500).amount, .001f)
        assertEquals(.4f, VideoLook().at(curves, 500).strengths.getValue(FinishEffect.Neon), .001f)
    }

    @Test fun maskCurvesAnimatePositionAndKeepShapeAndInversion() {
        val curves = emptyMap<EditChannel, List<EditKeyframe>>()
            .withKey(EditChannel.MaskX, 1_000, .8f, 0, 0f)
            .withKey(EditChannel.Thermal, 1_000, 1f, 0, 0f)
        val mask = ClipMask(shape = MaskShape.Diamond, inverted = true).at(curves, 500)
        assertEquals(.4f, mask.x, .001f)
        assertEquals(.75f, mask.size, .001f)
        assertEquals(MaskShape.Diamond, mask.shape)
        assertEquals(true, mask.inverted)
        assertEquals(0f, ClipMask().at(curves, 500).x, .001f)
        assertEquals(.5f, VideoLook().at(curves, 500).strengths.getValue(FinishEffect.Thermal), .001f)
    }

    @Test fun newTransitionsReturnToNeutralAndMatchAtTheJoin() {
        fun visual(type: ClipTransition, entering: Boolean, timeUs: Long): TransitionVisual {
            val window = TransitionWindow(type, 0, 1_000)
            return ClipTransitionWindows(if (entering) window else null, if (entering) null else window).visualAt(timeUs)
        }
        val white = TransitionVisual(brightness = 0f, white = 1f)
        assertEquals(white, visual(ClipTransition.DipWhite, true, 0))
        assertEquals(white, visual(ClipTransition.DipWhite, false, 1_000))
        assertEquals(TransitionVisual(), visual(ClipTransition.DipWhite, true, 1_000))
        assertEquals(-1f, visual(ClipTransition.SlideUp, true, 500).y, .001f)
        assertEquals(1f, visual(ClipTransition.SlideUp, false, 500).y, .001f)
        val zoom = visual(ClipTransition.Zoom, false, 500)
        assertEquals(1.275f, zoom.scale, .001f)
        assertEquals(.5f, zoom.brightness, .001f)
    }

    @Test fun onlyLinkedLayersInheritNullMotion() {
        val rig = LayerRig(.4f, -.2f, .5f, 10f, -5f, 30f)
        assertEquals(LayerRig.Identity, rig.forMember(false))
        val linked = rig.forMember(true).videoTransform()
        assertEquals(.2f, linked.positionX, .001f)
        assertEquals(-.1f, linked.positionY, .001f)
        assertEquals(.5f, linked.positionZ, .001f)
        assertEquals(30f, linked.z, .001f)
        assertEquals(VideoTransform(), rig.forMember(false).videoTransform())
    }
}
