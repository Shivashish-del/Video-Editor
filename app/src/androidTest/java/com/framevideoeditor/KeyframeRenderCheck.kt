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
        // These four operate on an existing matte. Keep the same luma key in both frames.
        val matteInputs = setOf(EditChannel.MatteChoker, EditChannel.MatteFringe,
            EditChannel.SolidMatte, EditChannel.CopyBackground)
        val groups = channels.groupBy { channel ->
            if (channel in matteInputs) return@groupBy "withMatte"
            val effect = channel.effect
            when (effect) {
                in motionCatalogEffects, in outputEffects -> effect?.category?.name
                in catalogVideoEffects -> "catalog"
                else -> "standard"
            }
        }
        groups.forEach { (_, batch) ->
            val needsMatte = batch.first() in matteInputs
            val base = if (needsMatte) VideoLook().withValue(EditChannel.LumaKey, 1f) else VideoLook()
            val effects = batch.mapNotNull { it.effect } + base.strengths.keys
            val finish = FinishEffects(catalogEnabled = effects.any { it in catalogVideoEffects },
                motionCatalog = effects.motionCatalogGroups(), outputCatalog = effects.outputCatalogGroups())
            val shader = finish.toGlShaderProgram(context, false)
            try {
                shader.configure(width, height)
                fun render(timeMs: Long, curves: EditCurves, tones: ToneCurves = emptyMap()): ByteArray {
                    GlUtil.focusFramebufferUsingCurrentContext(fbo, width, height)
                    finish.lookAt = { us -> base.at(curves, us / 1000).copy(tones = tones) }
                    shader.drawFrame(input, timeMs * 1000)
                    pixels.clear()
                    GLES20.glReadPixels(0, 0, width, height, GLES20.GL_RGBA, GLES20.GL_UNSIGNED_BYTE, pixels)
                    GlUtil.checkGlError()
                    pixels.rewind()
                    return ByteArray(pixels.capacity()).also { pixels.get(it) }
                }
                val originals = listOf(173L, 837L).associateWith { render(it, emptyMap()) }
                if (EditChannel.Brightness in batch) {
                    for (tone in ToneChannel.entries) {
                        val inverse = listOf(TonePoint(0,255), TonePoint(255,0))
                        val result = render(173L, emptyMap(), mapOf(tone to inverse))
                        check(!result.contentEquals(originals.getValue(173L))) { "Missing tone adjustment: $tone" }
                    }
                    check(render(173L, emptyMap()).contentEquals(originals.getValue(173L)))
                    println("TONE_CURVES_PASS")
                }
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
        // Echo and frame hold require two different source frames.
        val dark = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        dark.eraseColor(android.graphics.Color.BLACK)
        val second = GlUtil.createTexture(dark)
        dark.recycle()
        try {
            fun sequence(curves: EditCurves): ByteArray {
                val temporal = TemporalCatalogEffect()
                temporal.finishAt = { VideoLook().temporalFinish(curves, it / 1000L) }
                val program = temporal.toGlShaderProgram(context, false)
                try {
                    program.configure(width, height)
                    GlUtil.focusFramebufferUsingCurrentContext(fbo, width, height)
                    program.drawFrame(input, 0L)
                    program.drawFrame(second, 33000L)
                    pixels.clear()
                    GLES20.glReadPixels(0, 0, width, height, GLES20.GL_RGBA, GLES20.GL_UNSIGNED_BYTE, pixels)
                    GlUtil.checkGlError()
                    pixels.rewind()
                    return ByteArray(pixels.capacity()).also { pixels.get(it) }
                } finally { program.release() }
            }
            val original = sequence(emptyMap())
            for (effect in temporalEffects) {
                val channel = EditChannel.valueOf(effect.name)
                val keys = mapOf(channel to listOf(EditKeyframe(0, 1f), EditKeyframe(1000, .5f)))
                check(!original.contentEquals(sequence(keys))) { "No temporal change for $effect" }
            }
        } finally { GlUtil.deleteTexture(second) }
    } finally {
        GlUtil.deleteFbo(fbo)
        GlUtil.deleteTexture(input)
        GlUtil.deleteTexture(output)
        GlUtil.destroyEglSurface(display, surface)
        GlUtil.destroyEglContext(display, egl)
        EGL14.eglReleaseThread()
    }
    check(unchanged.isEmpty()) { "No pixel change for $unchanged of ${channels.size}" }
    val stroke = DrawPath(listOf(DrawPoint(.1f, .2f), DrawPoint(.9f, .8f)), -1, .13f)
    for (effect in catalogDrawingEffects) {
        val channel = EditChannel.valueOf(effect.name)
        val keys = mapOf(channel to listOf(EditKeyframe(0, 0f), EditKeyframe(1000, 1f)))
        fun draw(time: Long): Bitmap {
            val image = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
            val finish = VideoLook().at(keys, time).drawingFinish(channel == EditChannel.DrawingProgress)
            android.graphics.Canvas(image).paintDrawPaths(listOf(stroke), width.toFloat(), height.toFloat(), finish)
            return image
        }
        val first = draw(0)
        val last = draw(1000)
        check(!first.sameAs(last)) { "No drawing change for $effect" }
        first.recycle()
        last.recycle()
    }
    for (effect in textEffects) {
        val channel = EditChannel.valueOf(effect.name)
        val keys = mapOf(channel to listOf(EditKeyframe(0, 0f), EditKeyframe(250, 1f)))
        val text = TimedTextLayer("check", "PulseSplice 123456789", 0, 1000, curves = keys)
        check(text.textEffectFrame(0, 250) != text.textEffectFrame(250, 250)) { "No text change for $effect" }
    }
    val checked = channels.mapNotNull { it.effect }.toSet() + textEffects + catalogDrawingEffects + temporalEffects
    check(checked == EditChannel.entries.mapNotNull { it.effect }.toSet())
    return "PICTURE_KEYFRAMES_PASS count=${channels.size} animatedEffects=${checked.size}"
}
