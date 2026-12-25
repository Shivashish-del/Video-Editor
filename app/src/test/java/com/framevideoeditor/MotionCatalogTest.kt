package com.framevideoeditor

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class MotionCatalogTest {
    @Test fun allNewEffectsAreReachableInTheirGroups() {
        assertEquals(68, motionCatalogEffects.size)
        assertEquals(20, motionCatalogEffects.count(EffectGalleryFilter.Procedural::includes))
        assertEquals(12, motionCatalogEffects.count(EffectGalleryFilter.Motion::includes))
        assertEquals(7, motionCatalogEffects.count(EffectGalleryFilter.Repeat::includes))
        assertEquals(10, motionCatalogEffects.count(EffectGalleryFilter.Matte::includes))
        assertEquals(19, motionCatalogEffects.count(EffectGalleryFilter.Model::includes))
        assertTrue(EffectGalleryFilter.Matte.includes(FinishEffect.Vignette))
    }

    @Test fun strongestNonzeroModelDefinesTheRenderedGeometry() {
        assertEquals(-1 to 0f, activeModel(emptyMap()))
        assertEquals(1 to .8f, activeModel(mapOf(FinishEffect.ModelCube to .8f, FinishEffect.ModelTorus to .3f)))
        assertEquals(17 to .8f, activeModel(mapOf(FinishEffect.ModelCube to .8f, FinishEffect.ModelTorus to .8f)))
    }

    @Test fun shaderOnlyIncludesTheGroupsUsedByStaticOrAnimatedEffects() {
        val look = VideoLook().withValue(EditChannel.FractalRidges, .5f)
        val curves = emptyMap<EditChannel, List<EditKeyframe>>()
            .withKey(EditChannel.RadialWipe, 1_000L, .9f, 0L, 0f)
        assertEquals(setOf(EffectCategory.Matte, EffectCategory.Procedural), motionCatalogGroups(look, curves))
    }
}
