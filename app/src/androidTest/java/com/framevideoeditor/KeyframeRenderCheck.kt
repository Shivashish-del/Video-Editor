package com.framevideoeditor

import android.content.Context
import android.graphics.Bitmap
import android.opengl.EGL14
import android.opengl.GLES20
import androidx.media3.common.util.GlUtil
import androidx.media3.common.util.UnstableApi
import java.nio.ByteBuffer

/** Render the same input at the same media time with and without each individual curve. */
@UnstableApi
internal fun checkPictureKeyframes(context: Context): String {
    val width = 96
    val height = 64
    val display = GlUtil.getDefaultEglDisplay()
    val egl = GlUtil.createEglContext(display)
    val surface = GlUtil.createFocusedPlaceholderEglSurface(egl, display)
    val bitmap = Bitmap.createBitmap(IntArray(width * height) { i ->
        val x = i % width
        val y = i / width
        android.graphics.Color.rgb(x * 255 / width, y * 255 / height, (x * 19 + y * 13) % 256)
    }, width, height, Bitmap.Config.ARGB_8888)
    val input = GlUtil.createTexture(bitmap)
    bitmap.recycle()
    val output = GlUtil.createTexture(width, height, false)
    val fbo = GlUtil.createFboForTexture(output)
    val pixels = ByteBuffer.allocateDirect(width * height * 4)
    val unchanged = mutableListOf<String>()
    val channels = EditChannel.entries.filter {
        (it.picture || it == EditChannel.Filter) && !it.textEffect &&
            it.effect !in catalogDrawingEffects && it.effect !in temporalEffects
    }
    try {
        val groups = channels.groupBy { channel ->
            val effect = channel.effect
            when (effect) {
                in motionCatalogEffects, in outputEffects -> effect?.category?.name
                in catalogVideoEffects -> "catalog"
                else -> "standard"
            }
        }
        groups.forEach { (_, batch) ->
            val effects = batch.mapNotNull { it.effect }
            val finish = FinishEffects(catalogEnabled = effects.any { it in catalogVideoEffects },
                motionCatalog = effects.motionCatalogGroups(), outputCatalog = effects.outputCatalogGroups())
            val shader = finish.toGlShaderProgram(context, false)
            try {
                shader.configure(width, height)
                fun render(timeMs: Long, curves: EditCurves): ByteArray {
                    GlUtil.focusFramebufferUsingCurrentContext(fbo, width, height)
                    finish.lookAt = { us -> VideoLook().at(curves, us / 1000) }
                    shader.drawFrame(input, timeMs * 1000)
                    pixels.clear()
                    GLES20.glReadPixels(0, 0, width, height, GLES20.GL_RGBA, GLES20.GL_UNSIGNED_BYTE, pixels)
                    GlUtil.checkGlError()
                    pixels.rewind()
                    return ByteArray(pixels.capacity()).also { pixels.get(it) }
                }
                val originals = listOf(173L, 837L).associateWith { render(it, emptyMap()) }
                for (channel in batch) {
                    val target = if (channel.neutral == channel.range.endInclusive) channel.range.start
                        else channel.range.endInclusive
                    val points = emptyMap<EditChannel, List<EditKeyframe>>()
                        .withKey(channel, 150L, target, 0L, channel.neutral)
                        .withKey(channel, 1000L, channel.neutral, 0L, channel.neutral)
                    if (originals.none { (time, original) -> !original.contentEquals(render(time, points)) }) {
                        unchanged.add(channel.name)
                    }
                }
            } finally {
                shader.release()
            }
        }
    } finally {
        GlUtil.deleteFbo(fbo)
        GlUtil.deleteTexture(input)
        GlUtil.deleteTexture(output)
        GlUtil.destroyEglSurface(display, surface)
        GlUtil.destroyEglContext(display, egl)
        EGL14.eglReleaseThread()
    }
    check(unchanged.isEmpty()) { "No pixel change for $unchanged of ${channels.size}" }
    return "PICTURE_KEYFRAMES_PASS count=${channels.size}"
}
