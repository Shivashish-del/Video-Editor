package com.framevideoeditor

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.net.Uri
import android.opengl.GLES20
import androidx.media3.common.VideoFrameProcessingException
import androidx.media3.common.util.GlProgram
import androidx.media3.common.util.GlUtil
import androidx.media3.common.util.Size
import androidx.media3.common.util.UnstableApi
import androidx.media3.effect.BaseGlShaderProgram
import androidx.media3.effect.GlEffect
import java.util.IdentityHashMap
import kotlin.math.cos
import kotlin.math.sin

internal data class BlendArtwork(
    val fill: LayerFill,
    val kind: ShapeKind? = null,
    val filled: Boolean = true,
    val outlineColor: Int = -1
) {
    fun raster(image: Bitmap?): Bitmap? {
        val appearance = if (fill.mode == FillMode.None && kind?.open == false && !filled) LayerFill(color = outlineColor) else fill
        if (appearance.mode == FillMode.None) return Bitmap.createBitmap(1, 1, Bitmap.Config.ARGB_8888)
        if (appearance.mode == FillMode.Image && image == null) return null
        val side = 768
        return Bitmap.createBitmap(side, side, Bitmap.Config.ARGB_8888).also {
            val canvas = Canvas(it)
            if (kind == null) canvas.paintFillRectangle(appearance, image, side.toFloat(), side.toFloat())
            else canvas.renderShape(kind, side * .5f, side * .5f, side.toFloat(), 0f, appearance, image, 1f, filled)
        }
    }
}

internal fun ShapeLayer.blendArtwork() = BlendArtwork(appearance, kind, filled, color)

internal fun StickerTransform.blendArtwork(uri: Uri): BlendArtwork {
    val appearance = fill ?: LayerFill(mode = FillMode.Image, imageFit = ImageFillFit.Fit)
    return BlendArtwork(appearance.copy(imageUri = appearance.imageUri ?: uri))
}

internal data class BlendPose(
    val x: Float, val y: Float, val size: Float, val rotation: Float, val opacity: Float,
    val tiltX: Float = 0f, val tiltY: Float = 0f
)

internal data class BlendSource(val bitmap: Bitmap, val mode: LayerBlend, val poseAt: (Long) -> BlendPose?)

internal fun shapeBlendSource(shape: ShapeLayer, bitmap: Bitmap, startUs: Long, endUs: Long, sourceMs: (Long) -> Long = { it / 1_000 }): BlendSource =
    BlendSource(bitmap, shape.blend) { timeUs ->
        if (timeUs !in startUs until endUs) null else shape.at(sourceMs(timeUs)).let {
            BlendPose(it.x, it.y, it.size, -it.rotation, it.opacity)
        }
    }

internal fun imageBlendSource(
    transform: StickerTransform, bitmap: Bitmap, curves: EditCurves, sourceMs: (Long) -> Long = { it / 1_000 }, rigAt: (Long) -> LayerRig
): BlendSource = BlendSource(bitmap, transform.blend) { timeUs ->
    val timeMs = sourceMs(timeUs)
    val model = transform.at(curves, timeMs)
    val rig = rigAt(timeMs)
    val depthScale = (1f / (1f - rig.depth.coerceIn(-.8f, .8f) * .65f)).coerceIn(.55f, 2.8f)
    BlendPose((model.x + rig.x).coerceIn(-.9f, .9f), (model.y + rig.y).coerceIn(-.9f, .9f),
        IMAGE_LAYER_FRACTION * model.scale * depthScale, model.rotation + rig.rotation, model.opacity, rig.tiltX, rig.tiltY)
}

private const val LAYER_BLEND_FRAGMENT_SHADER = """
#ifdef GL_FRAGMENT_PRECISION_HIGH
precision highp float;
#else
precision mediump float;
#endif
uniform sampler2D uFrame;
uniform sampler2D uLayer;
uniform vec2 uFrameSize;
uniform vec4 uPose;
uniform vec2 uRotation;
uniform vec3 uTilt;
uniform float uMode;
uniform float uHdr;
varying vec2 vTexCoord;

float lum(vec3 c) { return dot(c, vec3(0.30, 0.59, 0.11)); }
float sat(vec3 c) { return max(c.r, max(c.g, c.b)) - min(c.r, min(c.g, c.b)); }
vec3 setSat(vec3 c, float value) {
    return (c - min(c.r, min(c.g, c.b))) * value / max(sat(c), 0.0001);
}
vec3 setLum(vec3 c, float value) {
    c += value - lum(c);
    float low = min(c.r, min(c.g, c.b));
    float high = max(c.r, max(c.g, c.b));
    if (low < 0.0) c = value + (c - value) * value / max(value - low, 0.0001);
    if (high > 1.0) c = value + (c - value) * (1.0 - value) / max(high - value, 0.0001);
    return clamp(c, 0.0, 1.0);
}
vec3 hardLight(vec3 lower, vec3 upper) {
    return mix(2.0 * lower * upper, 1.0 - 2.0 * (1.0 - lower) * (1.0 - upper), step(vec3(0.5), upper));
}
vec3 blend(vec3 b, vec3 s) {
    if (uMode < 0.5) return s;
    if (uMode < 1.5) return min(b, s);
    if (uMode < 2.5) return b * s;
    if (uMode < 3.5) return max(1.0 - (1.0 - b) / max(s, 0.0001), 0.0);
    if (uMode < 4.5) return max(b, s);
    if (uMode < 5.5) return 1.0 - (1.0 - b) * (1.0 - s);
    if (uMode < 6.5) return min(b + s, 1.0);
    if (uMode < 7.5) return min(b / max(1.0 - s, 0.0001), 1.0);
    if (uMode < 8.5) return hardLight(s, b);
    if (uMode < 9.5) {
        vec3 d = mix(((16.0 * b - 12.0) * b + 4.0) * b, sqrt(b), step(vec3(0.25), b));
        return mix(b - (1.0 - 2.0 * s) * b * (1.0 - b), b + (2.0 * s - 1.0) * (d - b), step(vec3(0.5), s));
    }
    if (uMode < 10.5) return hardLight(b, s);
    if (uMode < 11.5) return abs(b - s);
    if (uMode < 12.5) return b + s - 2.0 * b * s;
    if (uMode < 13.5) return max(b - s, 0.0);
    if (uMode < 14.5) return setLum(setSat(s, sat(b)), lum(b));
    if (uMode < 15.5) return setLum(setSat(b, sat(s)), lum(b));
    if (uMode < 16.5) return setLum(s, lum(b));
    return setLum(b, lum(s));
}
vec3 toWorkingRgb(vec3 rgb) {
    vec3 lo = rgb / 12.92;
    vec3 hi = pow((rgb + 0.055) / 1.055, vec3(2.4));
    vec3 linear = mix(lo, hi, step(vec3(0.04045), rgb));
    if (uHdr < 0.5) return linear;
    return vec3(
        dot(linear, vec3(0.6274, 0.3293, 0.0433)),
        dot(linear, vec3(0.0691, 0.9195, 0.0114)),
        dot(linear, vec3(0.0164, 0.0880, 0.8956)));
}

void main() {
    vec4 backdrop = texture2D(uFrame, vTexCoord);
    if (uMode < -0.5) {
        gl_FragColor = backdrop;
        return;
    }
    vec2 at = (vTexCoord - (0.5 + uPose.xy * 0.5)) * uFrameSize;
    vec2 rotated = vec2(uRotation.x * at.x + uRotation.y * at.y,
                       -uRotation.y * at.x + uRotation.x * at.y);
    vec2 flattened = vec2(rotated.x * uTilt.x + rotated.y * uTilt.z, rotated.y * uTilt.y);
    vec2 uv = 0.5 + vec2(flattened.x, -flattened.y) / max(uPose.z, 0.001);
    vec4 layer = vec4(0.0);
    if (all(greaterThanEqual(uv, vec2(0.0))) && all(lessThanEqual(uv, vec2(1.0)))) {
        layer = texture2D(uLayer, uv);
    }
    if (uMode > 17.5) {
        float keep = uMode < 18.5 ? layer.a : 1.0 - layer.a;
        gl_FragColor = backdrop * mix(1.0, keep, uPose.w);
        return;
    }
    float a = layer.a * uPose.w;
    if (a <= 0.0) {
        gl_FragColor = backdrop;
        return;
    }
    vec3 source = toWorkingRgb(clamp(layer.rgb / max(layer.a, 0.0001), 0.0, 1.0));
    vec3 base = clamp(backdrop.rgb / max(backdrop.a, 0.0001), 0.0, 1.0);
    vec3 mixed = blend(base, source);
    vec3 outputRgb = (1.0 - a) * backdrop.rgb + a * ((1.0 - backdrop.a) * source + backdrop.a * mixed);
    gl_FragColor = vec4(outputRgb, a + backdrop.a * (1.0 - a));
}
"""

@UnstableApi
internal class BlendLayerEffect : GlEffect {
    @Volatile var sources: List<BlendSource> = emptyList()

    override fun toGlShaderProgram(context: Context, useHdr: Boolean): BaseGlShaderProgram = Program(useHdr)

    private inner class Program(private val hdr: Boolean) : BaseGlShaderProgram(hdr, 1) {
        private val program = GlProgram(FRAME_VERTEX_SHADER, LAYER_BLEND_FRAGMENT_SHADER).apply {
            setBufferAttribute("aFramePosition", GlUtil.getNormalizedCoordinateBounds(), 4)
            setFloatUniform("uHdr", if (hdr) 1f else 0f)
        }
        private val sourcesByBitmap = IdentityHashMap<Bitmap, Int>()
        private var loadedSources: List<BlendSource>? = null
        private val textures = IntArray(2)
        private val framebuffers = IntArray(2)
        private val destinationFramebuffer = IntArray(1)
        private var width = 0
        private var height = 0

        override fun configure(inputWidth: Int, inputHeight: Int): Size {
            releaseScratch()
            width = inputWidth
            height = inputHeight
            program.setFloatsUniform("uFrameSize", floatArrayOf(width.toFloat(), height.toFloat()))
            return Size(width, height)
        }

        override fun drawFrame(inputTexId: Int, presentationTimeUs: Long) {
            val scene = sources
            val layers = scene.mapNotNull { source -> source.poseAt(presentationTimeUs)
                ?.takeIf { it.opacity > 0f }?.let { source to it } }
            GLES20.glGetIntegerv(GLES20.GL_FRAMEBUFFER_BINDING, destinationFramebuffer, 0)
            val blendEnabled = GLES20.glIsEnabled(GLES20.GL_BLEND)
            try {
                GLES20.glDisable(GLES20.GL_BLEND)
                if (loadedSources !== scene) {
                    val wanted = scene.map { it.bitmap }.toSet()
                    val iterator = sourcesByBitmap.entries.iterator()
                    while (iterator.hasNext()) {
                        val texture = iterator.next()
                        if (texture.key !in wanted) {
                            GlUtil.deleteTexture(texture.value)
                            iterator.remove()
                        }
                    }
                    loadedSources = scene
                }
                if (layers.isEmpty()) draw(inputTexId, inputTexId, -1f, BlendPose(0f, 0f, 1f, 0f, 0f))
                else {
                    var lower = inputTexId
                    layers.forEachIndexed { index, (source, pose) ->
                        if (index == layers.lastIndex) {
                            GlUtil.focusFramebufferUsingCurrentContext(destinationFramebuffer[0], width, height)
                        } else {
                            val slot = index % 2
                            if (textures[slot] == 0) {
                                textures[slot] = GlUtil.createTexture(width, height, hdr)
                                framebuffers[slot] = GlUtil.createFboForTexture(textures[slot])
                            }
                            GlUtil.focusFramebufferUsingCurrentContext(framebuffers[slot], width, height)
                        }
                        val upper = sourcesByBitmap.getOrPut(source.bitmap) { GlUtil.createTexture(source.bitmap) }
                        draw(lower, upper, source.mode.id.toFloat(), pose)
                        if (index < layers.lastIndex) lower = textures[index % 2]
                    }
                }
                GlUtil.checkGlError()
            } catch (error: Exception) {
                throw VideoFrameProcessingException(error, presentationTimeUs)
            } finally {
                GLES20.glBindFramebuffer(GLES20.GL_FRAMEBUFFER, destinationFramebuffer[0])
                if (blendEnabled) GLES20.glEnable(GLES20.GL_BLEND)
            }
        }

        private fun draw(lower: Int, upper: Int, mode: Float, pose: BlendPose) {
            val angle = Math.toRadians(pose.rotation.toDouble())
            val x = Math.toRadians(pose.tiltX.toDouble())
            val y = Math.toRadians(pose.tiltY.toDouble())
            val cx = cos(x)
            val cy = cos(y)
            program.use()
            program.setSamplerTexIdUniform("uFrame", lower, 0)
            program.setSamplerTexIdUniform("uLayer", upper, 1)
            program.setFloatUniform("uMode", mode)
            program.setFloatsUniform("uPose", floatArrayOf(pose.x, pose.y, pose.size * minOf(width, height), pose.opacity))
            program.setFloatsUniform("uRotation", floatArrayOf(cos(angle).toFloat(), sin(angle).toFloat()))
            program.setFloatsUniform("uTilt", floatArrayOf((1 / cy).toFloat(), (1 / cx).toFloat(), (-sin(x) * sin(y) / (cx * cy)).toFloat()))
            program.bindAttributesAndUniforms()
            GLES20.glDrawArrays(GLES20.GL_TRIANGLE_STRIP, 0, 4)
        }

        private fun releaseScratch() {
            for (i in textures.indices) {
                if (framebuffers[i] != 0) GlUtil.deleteFbo(framebuffers[i])
                if (textures[i] != 0) GlUtil.deleteTexture(textures[i])
                framebuffers[i] = 0
                textures[i] = 0
            }
        }

        override fun release() {
            try {
                releaseScratch()
                sourcesByBitmap.values.forEach { GlUtil.deleteTexture(it) }
                sourcesByBitmap.clear()
                program.delete()
            } finally {
                super.release()
            }
        }
    }
}
