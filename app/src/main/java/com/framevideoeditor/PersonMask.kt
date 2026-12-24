package com.framevideoeditor

import android.graphics.Bitmap
import android.net.Uri
import android.opengl.GLES20
import androidx.media3.common.util.GlProgram
import androidx.media3.common.util.GlUtil
import androidx.media3.common.util.UnstableApi
import com.google.android.gms.tasks.Tasks
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.segmentation.Segmentation
import com.google.mlkit.vision.segmentation.Segmenter
import com.google.mlkit.vision.segmentation.selfie.SelfieSegmenterOptions
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.concurrent.TimeUnit
import kotlin.math.roundToInt

internal data class BackgroundRemoval(
    val enabled: Boolean = false,
    val amount: Float = 1f,
    val feather: Float = .35f,
    val backdrop: Uri? = null
) {
    fun at(curves: EditCurves, timeMs: Long) = if (!enabled) this else copy(
        amount = curves.value(EditChannel.CutoutAmount, timeMs, amount),
        feather = curves.value(EditChannel.CutoutFeather, timeMs, feather)
    )
}

private const val MODEL_FRAGMENT_SHADER = """
precision mediump float;
uniform sampler2D uFrame;
varying vec2 vTexCoord;
void main() {
    vec3 linearRgb = clamp(texture2D(uFrame, vTexCoord).rgb, 0.0, 1.0);
    gl_FragColor = vec4(pow(linearRgb, vec3(0.454545)), 1.0);
}
"""

/** Segments downscaled frames on the effect's GL thread and uploads a confidence texture. */
@UnstableApi
internal class PersonMask(private val intervalUs: Long) {
    private var segmenter: Segmenter? = null
    private var sampleProgram: GlProgram? = null
    private var sampleTexture = 0
    private var sampleFramebuffer = 0
    private var maskTexture = 0
    private var width = 0
    private var height = 0
    private var lastPtsUs = Long.MIN_VALUE
    private var lastSource: String? = null
    private val savedFramebuffer = IntArray(1)
    private val savedViewport = IntArray(4)
    private var samplePixels = IntArray(0)
    private var readBuffer = ByteBuffer.allocateDirect(0)
    private var confidenceBitmap: Bitmap? = null
    private var confidencePixels = IntArray(0)

    fun texture(inputTexId: Int, inputWidth: Int, inputHeight: Int, timeUs: Long, source: String): Int {
        val scale = minOf(256f / minOf(inputWidth, inputHeight), 512f / maxOf(inputWidth, inputHeight), 1f)
        val targetWidth = (scale * inputWidth).roundToInt().coerceAtLeast(1)
        val targetHeight = (scale * inputHeight).roundToInt().coerceAtLeast(1)
        if (maskTexture != 0 && source == lastSource && targetWidth == width && targetHeight == height &&
            timeUs >= lastPtsUs && timeUs - lastPtsUs < intervalUs) return maskTexture

        val sample = readFrame(inputTexId, targetWidth, targetHeight)
        val client = segmenter ?: Segmentation.getClient(SelfieSegmenterOptions.Builder()
            .setDetectorMode(SelfieSegmenterOptions.SINGLE_IMAGE_MODE).enableRawSizeMask().build()).also { segmenter = it }
        val task = client.process(InputImage.fromBitmap(sample, 0))
        val mask = try {
            Tasks.await(task, 12, TimeUnit.SECONDS)
        } finally {
            if (task.isComplete) sample.recycle()
        }
        val target = confidenceBitmap?.takeIf { it.width == mask.width && it.height == mask.height }
            ?: Bitmap.createBitmap(mask.width, mask.height, Bitmap.Config.ARGB_8888).also {
                confidenceBitmap?.recycle()
                confidenceBitmap = it
                confidencePixels = IntArray(mask.width * mask.height)
            }
        val values = mask.buffer.order(ByteOrder.nativeOrder()).asFloatBuffer()
        for (i in confidencePixels.indices) {
            val gray = (values.get().coerceIn(0f, 1f) * 255f).roundToInt()
            confidencePixels[i] = 0xff000000.toInt() or (gray * 0x010101)
        }
        target.setPixels(confidencePixels, 0, mask.width, 0, 0, mask.width, mask.height)
        if (maskTexture == 0) maskTexture = GlUtil.createTexture(target)
        else GlUtil.setTexture(maskTexture, target)
        lastPtsUs = timeUs
        lastSource = source
        return maskTexture
    }

    fun invalidate() { lastSource = null }

    private fun readFrame(inputTexId: Int, targetWidth: Int, targetHeight: Int): Bitmap {
        GLES20.glGetIntegerv(GLES20.GL_FRAMEBUFFER_BINDING, savedFramebuffer, 0)
        GLES20.glGetIntegerv(GLES20.GL_VIEWPORT, savedViewport, 0)
        try {
            if (width != targetWidth || height != targetHeight) {
                releaseSampleBuffer()
                width = targetWidth
                height = targetHeight
                sampleTexture = GlUtil.createTexture(width, height, false)
                sampleFramebuffer = GlUtil.createFboForTexture(sampleTexture)
                samplePixels = IntArray(width * height)
                readBuffer = ByteBuffer.allocateDirect(width * height * 4).order(ByteOrder.LITTLE_ENDIAN)
            }
            val program = sampleProgram ?: GlProgram(FRAME_VERTEX_SHADER, MODEL_FRAGMENT_SHADER).apply {
                setBufferAttribute("aFramePosition", GlUtil.getNormalizedCoordinateBounds(), 4)
                sampleProgram = this
            }
            GLES20.glBindFramebuffer(GLES20.GL_FRAMEBUFFER, sampleFramebuffer)
            GLES20.glViewport(0, 0, width, height)
            program.use()
            program.setSamplerTexIdUniform("uFrame", inputTexId, 0)
            program.bindAttributesAndUniforms()
            GLES20.glDrawArrays(GLES20.GL_TRIANGLE_STRIP, 0, 4)
            readBuffer.clear()
            GLES20.glReadPixels(0, 0, width, height, GLES20.GL_RGBA, GLES20.GL_UNSIGNED_BYTE, readBuffer)
            GlUtil.checkGlError()
            val pixels = readBuffer.asIntBuffer()
            for (row in height - 1 downTo 0) {
                val offset = row * width
                for (column in 0 until width) {
                    val rgba = pixels.get()
                    samplePixels[offset + column] =
                        0xff000000.toInt() or ((rgba and 0xff) shl 16) or (rgba and 0xff00) or ((rgba ushr 16) and 0xff)
                }
            }
            return Bitmap.createBitmap(samplePixels, width, height, Bitmap.Config.ARGB_8888)
        } finally {
            GLES20.glBindFramebuffer(GLES20.GL_FRAMEBUFFER, savedFramebuffer[0])
            GLES20.glViewport(savedViewport[0], savedViewport[1], savedViewport[2], savedViewport[3])
        }
    }

    private fun releaseSampleBuffer() {
        if (sampleFramebuffer != 0) {
            GLES20.glDeleteFramebuffers(1, intArrayOf(sampleFramebuffer), 0)
            sampleFramebuffer = 0
        }
        if (sampleTexture != 0) {
            GlUtil.deleteTexture(sampleTexture)
            sampleTexture = 0
        }
    }

    fun release() {
        segmenter?.close()
        releaseSampleBuffer()
        if (maskTexture != 0) GlUtil.deleteTexture(maskTexture)
        sampleProgram?.delete()
        confidenceBitmap?.recycle()
    }
}
