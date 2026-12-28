package com.framevideoeditor

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Typeface
import android.opengl.EGL14
import android.opengl.EGLContext
import android.opengl.EGLSurface
import android.opengl.GLES20
import androidx.compose.runtime.*
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.media3.common.util.GlUtil
import androidx.media3.common.util.UnstableApi
import androidx.media3.effect.BaseGlShaderProgram
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlin.math.pow
import kotlin.math.roundToInt

internal const val EFFECT_SAMPLE_STRENGTH = .55f

internal enum class EffectGalleryFilter(val label: String) {
    All("All effects"), Blur("Blur"), Applied("Applied"), ColorLight("Color & Light"),
    DrawingEdge("Drawing & Edge"), Texture("Texture"), Distort("Distortion / Warp"),
    Procedural("Procedural"), Motion("Move / Transform"), Repeat("Repeat"), Matte("Matte / Mask / Key"), Model("3D"),
    Text("Text"), Visibility("Opacity / Visibility"), Other("Other");

    fun includes(effect: FinishEffect): Boolean = when (this) {
        All -> true
        Applied -> false
        Blur -> effect.category == EffectCategory.Blur || effect in listOf(FinishEffect.Mosaic, FinishEffect.Sharpen)
        ColorLight -> effect.category in listOf(EffectCategory.Color, EffectCategory.Light) || effect == FinishEffect.RgbSplit
        DrawingEdge -> effect.category == EffectCategory.DrawingEdge || effect in listOf(FinishEffect.Glow, FinishEffect.Halftone)
        Texture -> effect.category == EffectCategory.Texture
        Distort -> effect.category == EffectCategory.Distort
        Procedural -> effect.category == EffectCategory.Procedural
        Motion -> effect.category == EffectCategory.Motion
        Repeat -> effect.category == EffectCategory.Repeat
        Matte -> effect.category == EffectCategory.Matte || effect == FinishEffect.Vignette
        Model -> effect.category == EffectCategory.Model
        Text -> effect.category == EffectCategory.Text
        Visibility -> effect.category == EffectCategory.Visibility
        Other -> effect.category == EffectCategory.Other
    }
}

private val thumbnailRenderer = Mutex()

@Composable
internal fun EffectsGallery(clip: Clip?, selected: FinishEffect?, effects: List<FinishEffect>, strength: (FinishEffect) -> Float, onSelect: (FinishEffect) -> Unit) {
    val context = LocalContext.current
    val sample = rememberClipFrame(clip?.uri, clip?.let { it.startMs + it.length() / 4 } ?: 0L)
    val previews = remember(sample) { mutableStateMapOf<FinishEffect, ImageBitmap>() }
    val visible = remember(effects) { mutableStateMapOf<FinishEffect, Boolean>() }
    LaunchedEffect(sample, visible, effects) {
        val frame = sample ?: return@LaunchedEffect
        snapshotFlow { effects.filter { visible[it] == true } }.conflate().collect { onScreen ->
            // Match the shader variants used by individual clips. Combining every
            // catalog into one program can exhaust the GPU compiler on mobile.
            val batches = onScreen.filterNot(previews::containsKey).groupBy { effect ->
                when (effect) {
                    in motionCatalogEffects, in outputEffects -> effect.category.name
                    in catalogVideoEffects -> "catalog"
                    else -> "standard"
                }
            }
            for (batch in batches.values) {
                val results = thumbnailRenderer.withLock {
                    withContext(Dispatchers.Default) {
                        try {
                            renderEffectPreviews(context, frame, batch)
                        } catch (error: Exception) {
                            currentCoroutineContext().ensureActive()
                            android.util.Log.w("EffectsGallery", "Unable to render thumbnails", error)
                            emptyMap()
                        }
                    }
                }
                previews.putAll(results)
            }
        }
    }
    GalleryGrid(effects) { effect, modifier ->
        val card = modifier.onGloballyPositioned { coordinates ->
            visible[effect] = !coordinates.boundsInWindow().isEmpty
        }
        val amount = strength(effect)
        GalleryCard(effect.label, previews[effect] ?: sample, selected == effect, card,
            value = if (amount > 0f) "${(amount * 100).roundToInt()}%" else null, labelLines = 2) { onSelect(effect) }
    }
}

private val toLinear = IntArray(256) { ((it / 255f).pow(2.2f) * 255f).roundToInt() }
private val toDisplay = IntArray(256) { ((it / 255f).pow(1f / 2.2f) * 255f).roundToInt() }

@UnstableApi
private suspend fun renderEffectPreviews(
    context: Context, frame: ImageBitmap, effects: List<FinishEffect>
): Map<FinishEffect, ImageBitmap> {
    val source = frame.asAndroidBitmap()
    val scale = minOf(1f, 180f / maxOf(source.width, source.height))
    val width = (source.width * scale).roundToInt().coerceAtLeast(1)
    val height = (source.height * scale).roundToInt().coerceAtLeast(1)
    val scaled = Bitmap.createScaledBitmap(source, width, height, true)
    val pixels = IntArray(width * height)
    try { scaled.getPixels(pixels, 0, width, 0, 0, width, height) }
    finally { if (scaled !== source) scaled.recycle() }
    for (i in pixels.indices) {
        val pixel = pixels[i]
        pixels[i] = 0xff000000.toInt() or (toLinear[(pixel ushr 16) and 255] shl 16) or
            (toLinear[(pixel ushr 8) and 255] shl 8) or toLinear[pixel and 255]
    }
    val display = GlUtil.getDefaultEglDisplay()
    var egl: EGLContext = EGL14.EGL_NO_CONTEXT
    var surface: EGLSurface = EGL14.EGL_NO_SURFACE
    var program: BaseGlShaderProgram? = null
    var input = 0
    var output = 0
    var framebuffer = 0
    try {
        egl = GlUtil.createEglContext(display)
        surface = GlUtil.createFocusedPlaceholderEglSurface(egl, display)
        val upload = Bitmap.createBitmap(pixels, width, height, Bitmap.Config.ARGB_8888)
        try { input = GlUtil.createTexture(upload) } finally { upload.recycle() }
        output = GlUtil.createTexture(width, height, false)
        framebuffer = GlUtil.createFboForTexture(output)
        GlUtil.focusFramebufferUsingCurrentContext(framebuffer, width, height)
        val finish = FinishEffects(catalogEnabled = effects.any { it in catalogVideoEffects },
            motionCatalog = effects.motionCatalogGroups(), outputCatalog = effects.outputCatalogGroups())
        val shader = finish.toGlShaderProgram(context, false)
        program = shader
        shader.configure(width, height)
        val buffer = ByteBuffer.allocateDirect(pixels.size * 4).order(ByteOrder.LITTLE_ENDIAN)
        return effects.associateWith { effect ->
            currentCoroutineContext().ensureActive()
            val usesLabel = effect in textEffects || effect in temporalEffects || effect == FinishEffect.ParentingHelper
            val look = if (usesLabel) VideoLook()
                else VideoLook().withValue(EditChannel.valueOf(effect.name), EFFECT_SAMPLE_STRENGTH)
            finish.lookAt = { look }
            finish.effectClockAt = { if (effect == FinishEffect.FadeInOut) .18f else 1.2f }
            shader.drawFrame(input, 1_200_000)
            buffer.clear()
            GLES20.glReadPixels(0, 0, width, height, GLES20.GL_RGBA, GLES20.GL_UNSIGNED_BYTE, buffer)
            GlUtil.checkGlError()
            val rgba = buffer.asIntBuffer()
            for (i in pixels.indices) {
                val pixel = rgba.get()
                pixels[i] = 0xff000000.toInt() or (toDisplay[pixel and 255] shl 16) or
                    (toDisplay[(pixel ushr 8) and 255] shl 8) or toDisplay[(pixel ushr 16) and 255]
            }
            val bitmap = Bitmap.createBitmap(pixels, width, height, Bitmap.Config.ARGB_8888)
            if (effect in catalogDrawingEffects) {
                val samplePath = DrawPath(listOf(
                    DrawPoint(.16f, .29f), DrawPoint(.36f, .67f), DrawPoint(.56f, .31f),
                    DrawPoint(.76f, .71f), DrawPoint(.89f, .49f)
                ), 0xFFFFAA55.toInt(), .067f)
                android.graphics.Canvas(bitmap).paintDrawPaths(listOf(samplePath), width.toFloat(), height.toFloat(), look.drawingFinish())
            }
            if (usesLabel) {
                val layer = TimedTextLayer("sample", effect.sampleText(), 0, 3_000)
                    .withTextEffect(effect, EFFECT_SAMPLE_STRENGTH)
                val frame = layer.textEffectFrame(1_850)
                val label = when (effect) {
                    FinishEffect.ParentingHelper -> "Null"
                    FinishEffect.EchoKeyframes -> "Echo"
                    FinishEffect.TimeQuantization -> "Hold"
                    FinishEffect.TextRandomizer -> layer.copy(text = "TEXT 8391").textEffectFrame(450).label
                    else -> frame.label
                }
                val canvas = Canvas(bitmap)
                val x = width / 2f
                val y = height / 2f
                val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    textAlign = Paint.Align.CENTER
                    textSize = minOf(width, height) * .2f
                    color = android.graphics.Color.WHITE
                    typeface = Typeface.DEFAULT_BOLD
                    setShadowLayer(4f, 0f, 1f, android.graphics.Color.BLACK)
                }
                paint.textSize *= minOf(1f, .86f * width / paint.measureText(label).coerceAtLeast(1f))
                canvas.rotate(-frame.pose.rotation, x, y)
                canvas.drawText(label, x, y - (paint.ascent() + paint.descent()) / 2f, paint)
            }
            bitmap.asImageBitmap()
        }
    } finally {
        runCatching { program?.release() }
        if (framebuffer != 0) runCatching { GlUtil.deleteFbo(framebuffer) }
        if (input != 0) runCatching { GlUtil.deleteTexture(input) }
        if (output != 0) runCatching { GlUtil.deleteTexture(output) }
        runCatching { GlUtil.destroyEglSurface(display, surface) }
        runCatching { GlUtil.destroyEglContext(display, egl) }
        EGL14.eglReleaseThread()
    }
}
