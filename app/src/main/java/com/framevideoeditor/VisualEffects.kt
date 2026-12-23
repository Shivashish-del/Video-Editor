package com.framevideoeditor

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RadialGradient
import android.graphics.Shader

internal fun vignetteBitmap(amount: Float, size: Int = 512): Bitmap {
    val bitmap = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
    val canvas = Canvas(bitmap)
    val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    val alpha = (amount.coerceIn(0f, 1f) * 225f).toInt()
    paint.shader = RadialGradient(
        size / 2f, size / 2f, size * 0.72f,
        intArrayOf(0x00000000, 0x00000000, (alpha shl 24)),
        floatArrayOf(0f, 0.48f, 1f),
        Shader.TileMode.CLAMP
    )
    canvas.drawRect(0f, 0f, size.toFloat(), size.toFloat(), paint)
    return bitmap
}
