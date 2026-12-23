package com.framevideoeditor

internal fun colorAdjustMatrix(brightness: Float, contrast: Float, saturation: Float): FloatArray {
    val r = 0.213f
    val g = 0.715f
    val b = 0.072f
    val sr = (1f - saturation) * r
    val sg = (1f - saturation) * g
    val sb = (1f - saturation) * b
    return floatArrayOf(
        (sr + saturation) * contrast, sg * contrast, sb * contrast, 0f, brightness,
        sr * contrast, (sg + saturation) * contrast, sb * contrast, 0f, brightness,
        sr * contrast, sg * contrast, (sb + saturation) * contrast, 0f, brightness,
        0f, 0f, 0f, 1f, 0f
    )
}
