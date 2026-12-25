package com.framevideoeditor

import org.junit.Assert.assertEquals
import org.junit.Test

class LayerFillTest {
    @Test fun wideImageCanCoverFitOrStretchWithinSquare() {
        val cover = ImageFillFit.Fill.placement(2f, 1f)
        assertEquals(FillPlacement(2f, 1f), cover)
        assertEquals(-.5f, cover.left, .001f)

        val fit = ImageFillFit.Fit.placement(2f, 1f)
        assertEquals(FillPlacement(1f, .5f), fit)
        assertEquals(.25f, fit.top, .001f)
        assertEquals(FillPlacement(1f, 1f), ImageFillFit.Stretch.placement(2f, 1f))
    }

    @Test fun tallSourceUsesTheOtherAxisWithoutDistortion() {
        assertEquals(FillPlacement(1f, 4f), ImageFillFit.Fill.placement(.5f, 2f))
        assertEquals(FillPlacement(.25f, 1f), ImageFillFit.Fit.placement(.5f, 2f))
    }

    @Test fun oldShapesKeepTheirColorAndClippedShapesKeepTheNewFill() {
        val old = ShapeLayer("legacy", ShapeKind.Star, 500, 3_000, color = 0xFF663399.toInt())
        assertEquals(FillMode.Solid, old.appearance.mode)
        assertEquals(old.color, old.appearance.color)
        val fill = LayerFill(mode = FillMode.Gradient, angle = 45f)
        val clipped = old.copy(fill = fill).within(1_000, 2_000)
        assertEquals(fill, clipped?.appearance)
    }
}
